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
package inetsoft.report.composition.execution;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import inetsoft.analytic.composition.ViewsheetEngine;
import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.graph.data.DataSet;
import inetsoft.mv.*;
import inetsoft.report.*;
import inetsoft.report.composition.*;
import inetsoft.report.composition.graph.*;
import inetsoft.report.internal.Util;
import inetsoft.report.internal.table.*;
import inetsoft.report.lens.TextSizeLimitTableLens;
import inetsoft.report.script.formula.AssetQueryScope;
import inetsoft.report.script.viewsheet.*;
import inetsoft.sree.SreeEnv;
import inetsoft.sree.internal.SUtil;
import inetsoft.sree.schedule.ScheduleInfo;
import inetsoft.sree.security.*;
import inetsoft.uql.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.*;
import inetsoft.uql.erm.*;
import inetsoft.uql.jdbc.JDBCDataSource;
import inetsoft.uql.schema.UserVariable;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.script.VariableScriptable;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.uql.util.*;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCardData;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCardNames;
import inetsoft.uql.viewsheet.internal.richtitle.DataTime;
import inetsoft.uql.viewsheet.internal.richtitle.RichTitle;
import inetsoft.uql.viewsheet.internal.richtitle.RichTitleMatch;
import inetsoft.uql.viewsheet.internal.richtitle.SeriesKey;
import inetsoft.uql.viewsheet.internal.richtitle.TitleRun;
import inetsoft.uql.viewsheet.internal.richtitle.TitleScript;
import inetsoft.uql.viewsheet.internal.richtitle.TitleWriter;
import inetsoft.util.*;
import inetsoft.util.audit.ExecutionBreakDownRecord;
import inetsoft.util.log.LogContext;
import inetsoft.util.log.LogLevel;
import inetsoft.util.profile.ProfileUtils;
import inetsoft.util.script.*;
import inetsoft.util.script.graal.ScriptTimeoutGuard;
import inetsoft.util.script.graal.pool.WorksheetScriptEnv;
import inetsoft.util.stall.LockStallException;
import inetsoft.util.swap.DataUnavailable;
import inetsoft.util.swap.SwapFileReadException;
import inetsoft.web.viewsheet.service.SharedFilterService;
import inetsoft.web.vswizard.model.VSWizardConstants;
import inetsoft.web.vswizard.recommender.WizardRecommenderUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import inetsoft.web.viewsheet.command.SetDataFreshnessCommand;

import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.lang.ref.WeakReference;
import java.lang.reflect.Array;
import java.security.Principal;
import java.util.*;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Viewsheet sandbox, the box contains all data in a viewsheet, and refreshes
 * data accordingly when the contained viewsheet changes.
 *
 * @version 8.5
 * @author InetSoft Technology Corp
 */
public class ViewsheetSandbox implements Cloneable, ActionListener {
   /**
    * Constructor.
    * @param vs the specified viewsheet.
    * @param vmode viewsheet mode (defined in Viewsheet).
    * @param user the specified user.
    */
   public ViewsheetSandbox(Viewsheet vs, int vmode, Principal user, AssetEntry entry) {
      this(null, vs, vmode, user, true, entry, null);
   }

   public ViewsheetSandbox(Viewsheet vs, int vmode, Principal user, AssetEntry entry, String boxRid) {
      this(null, vs, vmode, user, true, entry, null, boxRid);
   }

   public ViewsheetSandbox(Viewsheet vs, int vmode, Principal user, boolean reset, AssetEntry entry,
                           String boxRid)
   {
      this(null, vs, vmode, user, reset, entry, null, boxRid);
   }

   /**
    * Constructor.
    * @param vs the specified viewsheet.
    * @param vmode viewsheet mode (defined in Viewsheet).
    * @param user the specified user.
    * @param reset <tt>true</tt> to reset the viewsheet sandbox.
    */
   public ViewsheetSandbox(Viewsheet vs, int vmode, Principal user,
                           boolean reset, AssetEntry entry) {
      this(null, vs, vmode, user, reset, entry, null);
   }

   /**
    * Constructor.
    * @param root the specified root box.
    * @param vs the specified viewsheet.
    * @param vmode viewsheet mode (defined in Viewsheet).
    * @param user the specified user.
    * @param reset <tt>true</tt> to reset the viewsheet sandbox.
    */
   public ViewsheetSandbox(ViewsheetSandbox root, Viewsheet vs, int vmode,
                           Principal user, boolean reset, AssetEntry entry,
                           List<String> parentVsIds)
   {
      this(root, vs, vmode, user, reset, entry, parentVsIds, null);
   }

   public ViewsheetSandbox(ViewsheetSandbox root, Viewsheet vs, int vmode,
                           Principal user, boolean reset, AssetEntry entry,
                           List<String> parentVsIds, String boxRid)
   {
      super();

      this.root = root == null ? this : root;
      this.exportSource = null;
      this.readTimes = new DataMap();
      this.myvars = new VariableTable();
      this.inheritedVars = Collections.synchronizedMap(new HashMap<>());
      this.vmode = vmode;
      this.entry = entry;
      this.nolimit = new HashSet<>();
      this.qmgrs = new ConcurrentHashMap<>();
      this.flyoverLocks = new ConcurrentHashMap<>();
      this.flyoverRequests = new ConcurrentHashMap<>();
      this.flyoverRunning = new ConcurrentHashMap<>();
      this.flyoverCancelled = ConcurrentHashMap.newKeySet();
      this.dmap = new DataMap();
      this.dKeyMap = new DataMap();
      this.fmap = new ConcurrentHashMap<>();
      this.fgens = new ConcurrentHashMap<>();
      this.scriptChangedFormSet = Collections.synchronizedSet(new HashSet<>());
      this.tmap = Collections.synchronizedMap(new HashMap<>());
      this.vset = Collections.synchronizedSet(new HashSet<>());
      this.bmap = new ConcurrentHashMap<>();
      this.images = new HashMap<>();
      this.painters = new HashMap<>();
      this.pairs = new SoftHashMap<>(0);
      this.metarep = new TableMetaDataRepository();
      this.user = user;
      this.rid = boxRid != null ? boxRid : XSessionService.getService().createSessionID(XSessionService.VIEWSHEET, null);
      this.parentVsIds = parentVsIds;
      this.thisLock = new UpgradableReadWriteLock(JavaScriptEngine::isScriptThread);
      // before any query, so results cached before the last source read are not accepted
      this.touchTS = ViewsheetRefreshTimes.get(entry);
      setViewsheet(vs, true);

      if(reset) {
         reset(new ChangedAssemblyList());
      }
   }

   /**
    * Constructor of an export view, see {@link #createExportView(Viewsheet)}.
    */
   private ViewsheetSandbox(ViewsheetSandbox source, ViewsheetSandbox root, Viewsheet vs) {
      this.root = root == null ? this : root;
      this.exportSource = source;
      this.vs = vs;
      // shared
      this.vmode = source.vmode;
      this.entry = source.entry;
      this.wbox = source.wbox;
      // the variables, and with them the record of which ones were inherited: with a record of its
      // own, a variable this view pushes would look like one the embedded viewsheet set itself
      this.myvars = source.myvars;
      this.inheritedVars = source.inheritedVars;
      this.thisLock = source.thisLock;
      this.user = source.user;
      this.rid = source.rid;
      this.oid = source.oid;
      this.parentVsIds = source.parentVsIds;
      this.pviewsheet = source.pviewsheet;
      this.scheduleInfo = source.scheduleInfo;
      this.openedBookmark = source.openedBookmark;
      this.binding = source.binding;
      this.isSafariOniOS = source.isSafariOniOS;
      this.ifiltering = source.ifiltering;
      this.mvDisabled = source.mvDisabled;
      this.lastOnInit = source.lastOnInit;
      this.onLoadExeced = source.onLoadExeced;
      this.parametersApplied = source.parametersApplied;
      this.parametersAppliedAssemblies.addAll(source.parametersAppliedAssemblies);
      this.selectionTS = source.selectionTS;
      this.touchTS = source.touchTS;
      this.execTS = source.execTS;
      this.cancelTs = source.cancelTs;
      this.normalColumns = new ConcurrentHashMap<>(source.normalColumns);
      this.nolimit = new HashSet<>(source.nolimit);
      // the data so far, from here on each has its own
      this.dmap = source.dmap.copyData();
      this.dKeyMap = source.dKeyMap.copyData();
      this.readTimes = source.readTimes.copyData();
      outputMaxRows.putAll(source.outputMaxRows);
      this.fmap = new ConcurrentHashMap<>(source.fmap);
      this.fgens = new ConcurrentHashMap<>(source.fgens);
      this.scriptChangedFormSet = copyOf(source.scriptChangedFormSet);
      this.vset = copyOf(source.vset);

      synchronized(source.tmap) {
         this.tmap = Collections.synchronizedMap(new HashMap<>(source.tmap));
      }

      this.limitMessages = source.limitMessages == null ? null :
         new ConcurrentHashMap<>(source.limitMessages);
      this.limitInfos = source.limitInfos == null ? null :
         new ConcurrentHashMap<>(source.limitInfos);

      // what is drawn, and the queries that can be cancelled
      this.images = new HashMap<>();
      this.painters = new HashMap<>();
      this.pairs = new SoftHashMap<>(0);
      this.qmgrs = new ConcurrentHashMap<>();
      this.flyoverLocks = new ConcurrentHashMap<>();
      this.flyoverRequests = new ConcurrentHashMap<>();
      this.flyoverRunning = new ConcurrentHashMap<>();
      this.flyoverCancelled = ConcurrentHashMap.newKeySet();
      this.metarep = new TableMetaDataRepository();
      this.bmap = new ConcurrentHashMap<>();
      vs.addActionListener(this);
      vs.addActionListener(metarep);
      this.scope = this.initScope = source.getScope().copyFor(this);

      if(root == null) {
         // a Composer preview runs the scripts before it makes the view, which doesn't run all of
         // them again, so the document would not say that one failed (#85586)
         this.exportSkippedScript = source.getExportSkippedScript();

         for(Map.Entry<String, ViewsheetSandbox> child : source.root.bmap.entrySet()) {
            if(vs.getAssembly(child.getKey()) instanceof Viewsheet embedded) {
               bmap.put(child.getKey(), new ViewsheetSandbox(child.getValue(), this, embedded));
            }
         }
      }
   }

   private static Set<String> copyOf(Set<String> names) {
      synchronized(names) {
         return Collections.synchronizedSet(new HashSet<>(names));
      }
   }

   /**
    * Create a private view of this sandbox for an export that draws a changed copy of its viewsheet
    * (#85033). It shares the worksheet sandbox, the variables and the lock, and starts with the data
    * and the form table edits of this one. Its viewsheet, its script scope and everything drawn
    * (view tables, graphs, images) are its own, so a request that runs meanwhile doesn't see the
    * copy. It can still change data that the export hasn't read yet, through what they share, as
    * for an export as designed.
    *
    * <p>Drop it after use, don't dispose it: the data belongs to this sandbox too.
    *
    * @param copy a clone of this sandbox's viewsheet.
    */
   public ViewsheetSandbox createExportView(Viewsheet copy) {
      lockRead();

      try {
         return new ViewsheetSandbox(this, null, copy);
      }
      finally {
         unlockRead();
      }
   }

   /**
    * Create a private view on a clone of this sandbox's viewsheet, made while no refresh is changing
    * it.
    *
    * @param change changes the clone before anything reads it.
    */
   public ViewsheetSandbox createExportView(Consumer<Viewsheet> change) {
      lockRead();

      try {
         Viewsheet copy = vs.clone();
         change.accept(copy);
         return createExportView(copy);
      }
      finally {
         unlockRead();
      }
   }

   /**
    * Get the name of the viewsheet.
    */
   public String getSheetName() {
      return entry != null ? entry.getSheetName() : "";
   }

   /**
    * Get the id.
    */
   public String getID() {
      return rid;
   }

   /**
    * Get the root id.
    */
   public String getTopBoxID() {
      if(this == root) {
         return getID();
      }

      return root.getID();
   }

   /**
    * Get the asset entry of the viewsheet.
    */
   public AssetEntry getAssetEntry() {
      return entry;
   }

   /**
    * Set the viewsheet.
    * @param vs the specified viewsheet.
    * @param resetRuntime when viewsheet is changed, the runtime should be cleared. This
    * is normally only necessary during design time when the viewsheet is modified. Otherwise
    * if the viewsheet is changed temporarily, the runtime should not be cleared or
    * script variables will be lost.
    */
   public void setViewsheet(Viewsheet vs, boolean resetRuntime) {
      if(vs == this.vs) {
         return;
      }

      if(this.vs != null) {
         this.vs.removeActionListener(this);
         this.vs.removeActionListener(metarep);
         Worksheet ws = getWorksheet();

         if(ws != null) {
            ws.removeActionListener(metarep);
         }
      }

      this.vs = vs;
      this.vs.addActionListener(this);
      this.vs.addActionListener(metarep);
      updateRootSandboxMap(vs.getAbsoluteName(), vs);

      // The worksheet sandbox reads the viewsheet's own variables (a condition's variable) through
      // this provider. Left pointing at the replaced viewsheet, it keeps reporting that one's
      // variables until the next resetRuntime() re-sets it -- e.g. after a save swapped the
      // runtime viewsheet and an edit followed, with no render in between.
      if(wbox != null) {
         wbox.setAdditionalVariableProvider(vs);
      }

      if(resetRuntime) {
         ViewsheetSandbox[] boxes = getSandboxes();

         for(ViewsheetSandbox innnerBox : boxes) {
            innnerBox.resetRuntime();
         }
      }
   }

   /**
    * Create a sandbox for the worksheet.
    */
   private void createAssetQuerySandbox(Worksheet ws) {
      wbox = new AssetQuerySandbox(ws);
      wbox.setViewsheetSandbox(this);
      wbox.setAdditionalVariableProvider(vs);
      wbox.setBaseUser(getUser());
      wbox.setFixingAlias(true);
      wbox.setVPMEnabled(!isMVEnabled() ||
         !vs.getViewsheetInfo().isBypassVPM());

      String val = SreeEnv.getProperty("query.preview.maxrow", "500000");
      wbox.setMaxRows(Integer.parseInt(val));
      AssetEntry entry = vs != null ? vs.getBaseEntry() : null;

      if(entry != null) {
         wbox.setWSName(entry.getSheetName());
         wbox.setWSEntry(entry);
      }

      try {
         wbox.refreshVariableTable(this.vs.getVariableTable());
      }
      catch(Exception ex) {
         LOG.warn("Failed to refresh the variable table", ex);
         List<Exception> exs = WorksheetService.ASSET_EXCEPTIONS.get();

         if(exs != null) {
            if(!(ex instanceof ConfirmDataException)) {
               exs.add(ex);
            }
         }
      }

      ws.addActionListener(metarep);
      wbox.setWorksheet(ws);
      wbox.setWSEntry(entry);

      // here refresh the column selection to apply changes
      Assembly[] arr = ws.getAssemblies(true);

      for(int i = 0; i < arr.length; i++) {
         try {
            wbox.refreshColumnSelection(arr[i].getName(), false);
         }
         catch(Exception ex) {
            if(!(ex instanceof ConfirmException)) {
               LOG.warn("Failed to refresh the column selection on assembly: " +
                  arr[i].getName(), ex);
            }

            List<Exception> exs = WorksheetService.ASSET_EXCEPTIONS.get();

            if(exs != null) {
               if(!(ex instanceof ConfirmDataException)) {
                  exs.add(ex);
               }
            }
         }
      }
   }

   /**
    * Make sure parent viewsheet hold the same viewsheet with viewsheetsandbox
    * of the embedded viewsheet.
    * @param vname  the embedded viewsheet assembly name.
    * @param vs     the new embedded viewsheet.
    */
   private void updateRootSandboxMap(String vname, Viewsheet vs) {
      if(root == null || root == this) {
         if(root != null && root.getViewsheet() == vs) {
            updateEmbeddedViewsheets(vs);
         }

         return;
      }

      Viewsheet rootViewsheet = root.getViewsheet();
      Viewsheet parentViewsheet = null;
      String name = null;
      int index = vname.lastIndexOf('.');

      if(index >= 0) {
         ViewsheetSandbox parentBox = root.bmap.get(vname.substring(0, index));

         if(parentBox != null) {
            parentViewsheet = parentBox.getViewsheet();
            name = vname.substring(index + 1);
         }
      }
      else {
         parentViewsheet = rootViewsheet;
         name = vname;
      }

      if(parentViewsheet != null && parentViewsheet.containsAssembly(name) &&
         root.bmap.get(vname) == this)
      {
         parentViewsheet.removeAssembly(name, false, true);
         parentViewsheet.addAssembly(vs, false, false, false);
      }
   }

   private void updateEmbeddedViewsheets(Viewsheet vs) {
      for(Assembly assembly : vs.getAssemblies()) {
         if(!(assembly instanceof Viewsheet)) {
            continue;
         }

         ViewsheetSandbox box = bmap.get(assembly.getAbsoluteName());

         if(box != null) {
            box.setViewsheet((Viewsheet) assembly, false);
            updateEmbeddedViewsheets((Viewsheet) assembly);
         }
      }
   }

   /**
    * Reset the runtime states. This is called if the definition of the
    * viewsheet or worksheet may have changed from external event so the
    * states can be reinitialized to be in sync.
    */
   public void resetRuntime() {
      lockWrite();

      try {
         Worksheet ws = getWorksheet();

         parametersApplied = false;
         parametersAppliedAssemblies.clear();
         metarep.clear();
         shrink();
         vs.resetWS();
         /*
           scope = null;
           // @by yanie: if scope is set to null, reset lastOnInit so the onInit
           // script can be reexecuted.
           lastOnInit = "";
         */
         // bug1429296619632
         // don't clear out scope because variable set in onInit would be lost.
         // if we also reset lastOnInit and force the onInit to execute again,
         // the code in onInit could override changes in other script
         scope = initScope;

         if(scope != null) {
            // set the correct name (instead of place holder __initViewsheetScope)
            scope.getScriptEnv().put("viewsheet", initScope);

            // fix bug1429769800355, refresh the assembly scriptable. Because
            // initScope only updated when processOnInit, the added assembly
            // scriptables not copied to initScope, and nerver sync the scriptables
            // in next processOnInit.
            scope.refreshScriptable();
         }

         // ws may be changed in resetWS, so wbox should be created after that
         if(ws != null) {
            AssetQuerySandbox wbox = this.wbox;

            if(wbox == null) {
               createAssetQuerySandbox(ws);
            }
            else {
               wbox.setWorksheet(ws);
               wbox.setAdditionalVariableProvider(vs);

               // refresh columns to make sure vpm hidden columns are applied
               for(Assembly assembly : ws.getAssemblies()) {
                  wbox.refreshColumnSelection(assembly.getAbsoluteName(), false, true);
               }
            }
         }
         else {
            this.wbox = null;
         }
      }
      catch(Exception e) {
         LOG.error("Failed to refresh assemblies: " + e, e);
      }
      finally {
         unlockWrite();
      }
   }

   /**
    * Marks hyperlink parameters as already applied to input assemblies, preventing
    * applyParameterToInput() from overwriting restored assembly values during the
    * reset(initing=true) call that follows an undo/redo checkpoint restore.
    * Must be called after resetRuntime() since that method clears the flag.
    * (Bug #74220 — Feature #72693 introduced applyParameterToInput which is
    *  re-triggered on every reset(initing=true), including after undo/redo.)
    */
   public void markParametersApplied() {
      parametersApplied = true;
      parametersAppliedAssemblies.clear();
   }

   /**
    * Reload the base worksheet of this viewsheet and of the embedded viewsheets that match
    * {@code affected}, after the stored worksheet was rewritten by a data source rename, and drop
    * the data cached from the old definition. The assemblies, selections, variables and undo
    * history are not changed, and the selections are applied to the new worksheet.
    *
    * @param rep      the asset repository.
    * @param affected tests whether a viewsheet's base worksheet was rewritten.
    * @param initial  the initial state of this viewsheet, which (Home) is built from.
    */
   public void reloadBaseWorksheets(AssetRepository rep, Predicate<Viewsheet> affected,
                                    Viewsheet initial)
      throws Exception
   {
      lockWrite();

      try {
         // closed while waiting for the lock, don't build a worksheet sandbox on it again
         if(disposed) {
            return;
         }

         Set<Viewsheet> reloaded = Collections.newSetFromMap(new IdentityHashMap<>());
         reloadBaseWorksheets(rep, vs, affected, reloaded);

         if(!reloaded.isEmpty()) {
            resetReloaded(reloaded);
         }

         // the initial state is another sheet after a bookmark or undo replaced this one. One
         // without a worksheet, restored after failover, is loaded in full when it is used
         if(initial != null && initial != vs && initial.getBaseWorksheet() != null) {
            reloadBaseWorksheets(rep, initial, affected, new HashSet<>());
         }
      }
      finally {
         unlockWrite();
      }
   }

   private static void reloadBaseWorksheets(AssetRepository rep, Viewsheet sheet,
                                            Predicate<Viewsheet> affected,
                                            Set<Viewsheet> reloaded)
      throws Exception
   {
      if(affected.test(sheet)) {
         sheet.reloadBaseWorksheetKeepingData(rep);
         reloaded.add(sheet);
      }

      for(Assembly assembly : sheet.getAssemblies()) {
         if(assembly instanceof Viewsheet child) {
            reloadBaseWorksheets(rep, child, affected, reloaded);
         }
      }
   }

   private void resetReloaded(Set<Viewsheet> reloaded) {
      if(this == root || reloaded.contains(vs)) {
         boolean applied = parametersApplied;
         resetRuntime();

         // otherwise the next reset writes the passed parameters over the user's input values
         if(applied) {
            markParametersApplied();
         }

         reapplySelections();

         for(Assembly assembly : vs.getAssemblies()) {
            resetDataMap(assembly.getName());
            clearGraph(assembly.getName());
         }
      }

      for(ViewsheetSandbox box : bmap.values()) {
         box.resetReloaded(reloaded);
      }
   }

   /**
    * Put the conditions of the current selections on the tables of a reloaded worksheet. They
    * are runtime state of the worksheet tables, which a copy read from storage doesn't have,
    * and resetRuntime() doesn't apply the selections.
    */
   private void reapplySelections() {
      if(wbox == null) {
         return;
      }

      Set<String> tables = vs.getSelectionAssemblyStream()
         .flatMap(selection -> getDependentTableNames(selection).stream())
         .filter(Objects::nonNull)
         .collect(Collectors.toSet());

      for(String table : tables) {
         try {
            applySelectionConditions(Set.of(table));
         }
         catch(Exception ex) {
            LOG.warn("Failed to apply the selections to table {} of viewsheet {}",
                     table, getSheetName(), ex);
         }
      }
   }

   /**
    * Get the viewsheet in this sandbox.
    * @return the viewsheet contained in this sandbox.
    */
   public Viewsheet getViewsheet() {
      return vs;
   }

   /**
    * Create a lightweight sandbox that reports {@code temp} as its viewsheet, for running one
    * query against a throwaway clone of the sheet.
    *
    * <p>The alternative -- {@link #setViewsheet(Viewsheet, boolean)} -- publishes the clone into
    * this sandbox's single shared {@code vs} field, where every other thread sees it. Two
    * overlapping requests then swap each other's clone, and because each captures the other's
    * clone as the "original" to restore, the sandbox can be left pointing at a throwaway clone for
    * the rest of the session with the real viewsheet stripped of its action listeners. Nothing
    * serializes those requests: the selection path holds only a shared read lock, and the nested
    * query drops the sandbox lock outright in {@code VSAQuery#getDataWithoutSandboxLock}. The same
    * idiom in the export paths produced null table lenses and apparent hangs (bug #76576).
    *
    * <p>A lock cannot fix it: a thread parked in {@code restoreLocks()} while holding a swap lock
    * would deadlock against a thread holding the sandbox write lock and waiting for that lock.
    *
    * <p>This is a shallow copy, the same idiom as {@link #getMVDisabledBox(VSAssembly)}: the
    * returned sandbox points at the same id, mode, user, asset entry, variable table, MV state,
    * lock, metadata repository, {@code wbox} and caches, and differs only in which viewsheet it
    * reports. Sharing the lock matters -- the nested query still locks and unlocks the real
    * sandbox. Sharing {@code wbox} matters too: the query still executes through the original
    * {@code AssetQuerySandbox} over the original worksheet, exactly as it did under the swap,
    * which never rebuilt {@code wbox} either ({@code setViewsheet(vs, false)} does not reach
    * {@code createAssetQuerySandbox()}). Because the state is shared, the result must
    * <b>not</b> be disposed; call {@link #releaseTemporaryBox(ViewsheetSandbox)} instead.
    *
    * <p><b>Three limits a caller must respect</b>, all from the fact that a shallow copy shares
    * object <i>references</i> while non-final fields are snapshots, and that this sandbox's
    * collaborators are bound to <i>this</i> object rather than to the copy:
    *
    * <ol>
    * <li><b>Scriptables for assemblies that exist only in {@code temp} will not resolve.</b>
    * {@code getScope()} returns the {@link inetsoft.report.script.viewsheet.ViewsheetScope} built
    * for <i>this</i> sandbox, and its fallback lookup tests
    * {@code box.getViewsheet().containsAssembly(name)} against the real sheet. So
    * {@code executeDynamicValue()} on a temp-only assembly gets a null scriptable. That is
    * harmless only while such an assembly's dynamic values are already-resolved literals -- which
    * is true of the calc-field measure crosstab, whose column, formula and group values are all
    * plain strings. A caller that needs {@code =script} or {@code $variable} values on a
    * temp-only assembly cannot use this.</li>
    * <li><b>{@code disposed} is a snapshot.</b> If the real sandbox is disposed while the copy is
    * in use, the copy's {@code disposed} guards will not fire. Keep the copy short-lived.</li>
    * <li><b>Events fired by {@code temp} are handled against the real sheet.</b>
    * {@link #actionPerformed} resolves names against {@code this.vs}, so a name present in both
    * sheets would reset or cancel the <i>real</i> assembly. The calc-field measure path is safe
    * because it adds and removes its crosstab with {@code fireEvent=false}.</li>
    * </ol>
    */
   ViewsheetSandbox createTemporaryBox(Viewsheet temp) {
      try {
         ViewsheetSandbox tempBox = (ViewsheetSandbox) this.clone();
         tempBox.vs = temp;
         // registered on the clone for the duration, mirroring what setViewsheet() did, so edits
         // to it still reach this sandbox and the metadata repository. The real viewsheet keeps
         // its own registration; the old swap de-registered it and, on restore, re-added metarep
         // only to the *clone's* worksheet (getWorksheet() resolved against the clone by then),
         // permanently dropping the real worksheet's metarep listener.
         temp.addActionListener(this);
         temp.addActionListener(metarep);

         return tempBox;
      }
      catch(CloneNotSupportedException ex) {
         throw new IllegalStateException("ViewsheetSandbox is Cloneable", ex);
      }
   }

   /** Undo the listener registration done by {@link #createTemporaryBox(Viewsheet)}. */
   void releaseTemporaryBox(ViewsheetSandbox tempBox) {
      if(tempBox == null) {
         return;
      }

      Viewsheet temp = tempBox.vs;

      if(temp != null) {
         temp.removeActionListener(this);
         temp.removeActionListener(metarep);
      }
   }

   /**
    * Get the base worksheet.
    */
   public Worksheet getWorksheet() {
      return vs == null ? null : vs.getBaseWorksheet();
   }

   /**
    * Get the variable table.
    */
   public VariableTable getVariableTable() {
      return wbox == null ? myvars : wbox.getVariableTable();
   }

   /**
    * Get the selections.
    * @return the selections, name -> SelectionVSAssembly.
    */
   public Hashtable<String, SelectionVSAssembly> getSelections() {
      return wbox == null ? new Hashtable<>() : wbox.getSelections();
   }

   /**
    * Get the command that tells the viewer when the data on screen was fetched, if it
    * changed since the last call (bug #83868).
    * @return the command or null when there is nothing new.
    */
   public SetDataFreshnessCommand getDataFreshnessCommand() {
      if(root != null && root != this) {
         return root.getDataFreshnessCommand();
      }

      AssetQuerySandbox wbox0 = wbox;
      Viewsheet vs0 = vs;

      if(disposed || wbox0 == null || vs0 == null) {
         return null;
      }

      return dataFreshness.update(DataFreshnessTracker.collect(vs0, wbox0));
   }

   /**
    * Get the asset query sandbox.
    */
   public AssetQuerySandbox getAssetQuerySandbox() {
      if(disposed && wbox == null) {
         LOG.debug("Worksheet/viewsheet has expired: {}", getSheetName());
         throw new ExpiredSheetException(getID(), getUser());
      }

      return wbox;
   }

   /**
    * Return the viewsheet mode;
    */
   public int getMode() {
      return vmode;
   }

   /**
    * Set the user of the sandbox.
    * @param user the specified principal.
    */
   public void setUser(Principal user) {
      this.user = user;

      for(ViewsheetSandbox box : bmap.values()) {
         box.setUser(user);
      }

      if(wbox != null) {
         wbox.setBaseUser(user);
      }
   }

   /**
    * Get the user of the sandbox.
    * @return the user of the sandbox.
    */
   public Principal getUser() {
      return user;
   }

   /**
    * Get the specific query manager for tracking the query of an assembly.
    */
   public QueryManager getQueryManager(String name) {
      int index = name.lastIndexOf('.');

      if(index >= 0) {
         ViewsheetSandbox box = getSandbox(name.substring(0, index));
         name = name.substring(index + 1);
         return box.getQueryManager(name);
      }

      QueryManager qmgr = qmgrs.get(name);

      if(qmgr == null) {
         synchronized(qmgrs) {
            boolean cancelable =
               name == null || !name.startsWith(VSWizardConstants.TEMP_CROSSTAB_NAME);
            qmgr = qmgrs.computeIfAbsent(name, k -> new QueryManager(cancelable));
         }
      }

      return qmgr;
   }

   /**
    * Get the lock object used to serialize concurrent flyover requests (e.g. two different
    * source assemblies flying over the same target) that would otherwise race on the target
    * assembly's shared query/condition state. One lock per assembly name, scoped to this
    * sandbox instance so it is reclaimed with it, mirroring {@link #getQueryManager(String)}.
    */
   public Object getFlyoverLock(String name) {
      return flyoverLocks.computeIfAbsent(name, k -> new Object());
   }

   /**
    * Register a new flyover request from the source assembly against the target assembly,
    * making it the latest request for that target. This is called before the request waits
    * for the target's flyover lock (see {@link #getFlyoverLock(String)}), which an earlier
    * request holds for its whole execution. If a request is running against the target (see
    * {@link #beginFlyoverRequest(String, FlyoverRequest)}) and has a different source or
    * different conditions, its query is obsolete and is cancelled here, and the
    * target is marked so that the next request that actually runs against it re-executes it
    * (see {@link #clearFlyoverCancelled(String)}). A request still waiting for the lock is
    * superseded and does not run against the target.
    *
    * @param name       the absolute name of the flyover target assembly.
    * @param source     the absolute name of the assembly the flyover comes from.
    * @param conditions the flyover conditions of the request.
    *
    * @return the new request.
    */
   public FlyoverRequest startFlyoverRequest(String name, String source, String conditions) {
      // registration and cancel are atomic, so a cancel on behalf of an older request can
      // never run after a newer request is registered and cancel the newer request's query
      synchronized(flyoverRequests) {
         FlyoverRequest request = new FlyoverRequest(source, conditions);
         flyoverRequests.put(name, request);
         // only cancel while a request is running, the target's flyover lock then guarantees
         // that no other flyover (e.g. a table/crosstab flyover) is running on it
         FlyoverRequest running = flyoverRunning.get(name);

         if(running != null && (!Tool.equals(running.source, source) ||
            !Tool.equals(running.conditions, conditions)))
         {
            flyoverCancelled.add(name);
            getQueryManager(name).cancel();
         }

         return request;
      }
   }

   /**
    * Mark the request as running against the target. Called while holding the target's
    * flyover lock, before applying the request's conditions.
    *
    * @return <tt>true</tt> if the request is still the latest one registered for the target
    *         and should run, <tt>false</tt> if it has been superseded by a newer request.
    */
   public boolean beginFlyoverRequest(String name, FlyoverRequest request) {
      synchronized(flyoverRequests) {
         if(request == null || flyoverRequests.get(name) != request) {
            return false;
         }

         flyoverRunning.put(name, request);
         return true;
      }
   }

   /**
    * Mark the request started by {@link #beginFlyoverRequest(String, FlyoverRequest)} as
    * finished.
    */
   public void endFlyoverRequest(String name, FlyoverRequest request) {
      synchronized(flyoverRequests) {
         flyoverRunning.remove(name, request);
      }
   }

   /**
    * Clear the flag set when {@link #startFlyoverRequest(String, String, String)} cancelled the
    * target's query. Called while holding the target's flyover lock before applying the
    * conditions, the target must be re-executed even if its conditions are unchanged when this
    * returns <tt>true</tt>, since the conditions may have been applied by a request whose query
    * was cancelled.
    *
    * @return <tt>true</tt> if the target's query was cancelled since the last call.
    */
   public boolean clearFlyoverCancelled(String name) {
      return flyoverCancelled.remove(name);
   }

   /**
    * A flyover request registered by {@link #startFlyoverRequest(String, String, String)}.
    * Requests are compared by identity.
    */
   public static final class FlyoverRequest {
      private FlyoverRequest(String source, String conditions) {
         this.source = source;
         this.conditions = conditions;
      }

      private final String source;
      private final String conditions;
   }

   /**
    * Get the general query manager for tracking queries in this sandbox.
    */
   public QueryManager getQueryManager() {
      return queryMgr;
   }

   /**
    * Get all query managers for tracking the query of this viewsheet.
    */
   public Collection<QueryManager> getQueryManagers() {
      List<QueryManager> mgrs = new ArrayList<>(qmgrs.values());
      mgrs.add(queryMgr);
      return mgrs;
   }

   /**
    * Cancels all queries managed by this sandbox.
    */
   public void cancelAllQueries() {
      cancelAllQueries(false, false);
   }

   /**
    * Cancels all queries managed by this sandbox.
    */
   private void cancelAllQueries(boolean wizard, boolean forChange) {
      Iterator it = qmgrs.keySet().iterator();
      QueryManager queryManager = null;

      while(it.hasNext()) {
         Object key = it.next();

         if(key == null) {
            continue;
         }

         queryManager = qmgrs.get(key + "");

         // a wizard cancel must not kill the wizard's own data probes (the non-cancelable
         // _temp_crosstab_N query managers), see getQueryManager(String)
         if(queryManager != null && (!wizard || queryManager.isCancelable())) {
            cancel(queryManager, forChange);
         }
      }

      if(queryMgr != null) {
         cancel(queryMgr, forChange);
      }

      resetScriptable();
      clearScriptableDataArrays();
      cancelTs = System.currentTimeMillis();

      if(scope != null) {
         scope.resetStartTime();
      }
   }

   private static void cancel(QueryManager qmgr, boolean forChange) {
      if(forChange) {
         qmgr.cancelForChange();
      }
      else {
         qmgr.cancel();
      }
   }

   /**
    * Get the last execution time.
    */
   public long getLastExecutionTime() {
      return execTS;
   }

   /**
    * Get the touch viewsheet timestamp.
    */
   public long getTouchTimestamp() {
      if(root != null) {
         return Math.max(touchTS, root.touchTS);
      }

      return touchTS;
   }

   /**
    * Set the touch viewsheet timestamp.
    */
   public void setTouchTimestamp(long touchTS) {
      this.touchTS = touchTS;
   }

   /**
    * Gets the time at which the queries were last cancelled.
    * @return the cancel timestamp or <tt>-1</tt> if never cancelled.
    */
   private long getCancelTimestamp() {
      if(root != null) {
         return root.cancelTs;
      }

      return cancelTs;
   }

   /**
    * Get the schedule info.
    */
   public ScheduleInfo getScheduleInfo() {
      return (root != null && root != this) ? root.getScheduleInfo()
         : scheduleInfo;
   }

   /**
    * Check if schedule action should be executed.
    */
   public boolean isScheduleAction() {
      return (root != null && root != this) ? root.isScheduleAction()
         : scheduleInfo.isScheduleAction();
   }

   /**
    * Set if schedule action should be executed. Set to false to cancel the
    * scheduled task.
    */
   public void setScheduleAction(ScheduleInfo sinfo) {
      if(root != null && root != this) {
         root.setScheduleAction(sinfo);
      }
      else {
         sinfo.setScheduleAction(
            this.scheduleInfo.isScheduleAction() && sinfo.isScheduleAction());
         this.scheduleInfo = sinfo;

         // the scheduled task reads it from its own sandbox after the export
         if(exportSource != null) {
            exportSource.setScheduleAction(sinfo);
         }
      }
   }

   public void cancel() {
      cancel(false);
   }

   /**
    * Cancel this viewsheet sandbox.
    */
   public void cancel(boolean wizard) {
      cancel(wizard, false);
   }

   /**
    * Cancel this viewsheet sandbox.
    * @param forChange <tt>true</tt> if a newer change of the viewsheet cancels it, see
    *                  QueryManager.cancelForChange().
    */
   private void cancel(boolean wizard, boolean forChange) {
      Assembly[] arr = vs == null ? new Assembly[0] : vs.getAssemblies(false, false, true);

      // cancel graph pair
      for(int i = 0; i < arr.length; i++) {
         String name = arr[i].getName();
         VGraphPair pair = pairs.remove(name);

         if(pair != null) {
            pair.cancel();

            if(pair.getData() != null) {
               pair.getData().dispose();
            }
         }
      }

      // cancel executing queries
      cancelAllQueries(wizard, forChange);
      // cancel pending queries
      AssetDataCache.getCache().cancel(rid, !wizard);
   }

   /**
    * Dispose this viewsheet sandbox.
    */
   public void dispose() {
      disposed = true;

      try {
         getQueryManager().cancel(); // cancel executing queries
      }
      catch(Exception ex) {
         LOG.warn("Failed to cancel query manager during dispose", ex);
      }

      try {
         metarep.dispose();
      }
      catch(Exception ex) {
         LOG.warn("Failed to dispose metarep during dispose", ex);
      }

      if(wbox != null) {
         try {
            wbox.dispose();
         }
         catch(Exception ex) {
            LOG.warn("Failed to dispose worksheet sandbox during dispose", ex);
         }

         wbox = null;
      }

      // dispose data
      try {
         dmap.dispose();
      }
      catch(Exception ex) {
         LOG.warn("Failed to dispose dmap during dispose", ex);
      }

      try {
         dKeyMap.dispose();
      }
      catch(Exception ex) {
         LOG.warn("Failed to dispose dKeyMap during dispose", ex);
      }

      tmap.clear();

      try {
         cancel();
      }
      catch(Exception ex) {
         LOG.warn("Failed to cancel during dispose", ex);
      }

      nolimit.clear();

      // dispose view
      vset.clear();
      painters.clear();
      pairs.clear();
      images.clear();

      disposeSandbox();
   }

   // dispose sandbox
   public void disposeSandbox() {
      List<String> list = new ArrayList<>(bmap.keySet());

      for(String name : list) {
         ViewsheetSandbox box = bmap.remove(name);

         if(box != null) {
            try {
               box.dispose();
            }
            catch(Exception ex) {
               LOG.warn("Failed to dispose nested sandbox: {}", name, ex);
            }
         }
      }

      bmap.clear();
   }

   /**
    * Get the scope for executing formulas. The scope should contain all
    * data tables.
    * @return the scope for executing formulas.
    */
   public ViewsheetScope getScope() {
      ViewsheetScope scope = this.scope;

      // avoid synchronized
      if(scope != null) {
         return scope;
      }

      AssetQuerySandbox wbox = this.wbox;

      if(wbox == null) {
         lockRead();

         try {
            wbox = this.wbox;
         }
         finally {
            unlockRead();
         }
      }

      synchronized(scopeLock) {
         scope = this.scope;

         if(scope == null && initScope != null) {
            this.scope = scope = initScope;
         }

         if(scope == null) {
            scope = new ViewsheetScope(this, wbox != null);
            scope.setMode(vmode == Viewsheet.SHEET_DESIGN_MODE ?
                          AssetQuerySandbox.LIVE_MODE :
                          AssetQuerySandbox.RUNTIME_MODE);

            // chain viewsheet scope with worksheet scope
            if(wbox != null) {
               AssetQueryScope wscope = new AssetQueryScope(wbox);
               wscope.setMode(scope.getMode());
               JavaScriptEngine.addToPrototype(scope, wscope);
               scope.getScriptEnv().put("worksheet", wscope);
            }

            this.scope = scope;
            scope.getScriptEnv().put("pviewsheet", pviewsheet);
         }
      }

      AssetQuerySandbox.addMessageAttributes(getVariableTable());
      return scope;
   }

   /**
    * Set the drill-from viewsheet scope.
    */
   public void setPViewsheet(Object pviewsheet) {
      // always set pviewsheet so a script using pviewsheet won't fail
      this.pviewsheet = pviewsheet != null ? pviewsheet : new PViewsheetScriptable();
      ViewsheetScope scope = this.scope;

      if(scope != null) {
         scope.getScriptEnv().put("pviewsheet", pviewsheet);
      }
   }

   /**
    * Check if is in runtime mode.
    */
   public boolean isRuntime() {
      return vmode == Viewsheet.SHEET_RUNTIME_MODE;
   }

   /**
    * Get the sandbox of a sub viewsheet.
    * @param name the specified viewsheet name.
    * @return the sandbox of the specified sub viewsheet.
    */
   public ViewsheetSandbox getSandbox(String name) {
      if(root != this && root.getViewsheet().getAssembly(name) != null) {
         return root.getSandbox(name);
      }

      Viewsheet svs = (Viewsheet) vs.getAssembly(name);

      if(svs == null) {
         return null;
      }

      ViewsheetSandbox box = bmap.get(name);

      if(box == null) {
         lockWrite();

         try {
            box = bmap.get(name);

            if(box == null) {
               try {
                  AssetEntry entry = svs.getEntry();
                  AssetQuerySandbox wbox = root.getAssetQuerySandbox();
                  VariableTable vars = wbox == null ? null : wbox.getVariableTable();
                  Hashtable selections = wbox == null ? null : wbox.getSelections();
                  box = new ViewsheetSandbox(root, svs, vmode, getUser(), false, entry,
                                             computeParentVsIds(name));

                  if(vars != null) {
                     Enumeration iter = vars.keys();
                     VariableTable vtable = box.getVariableTable();

                     while(vtable != null && iter.hasMoreElements()) {
                        String key = (String) iter.nextElement();
                        Object val = vars.get(key);
                        vtable.put(key, val);
                        box.inheritedVars.put(key, val);
                     }
                  }

                  if(selections != null) {
                     Enumeration iter = selections.keys();
                     Hashtable sel = box.getSelections();

                     while(sel != null && iter.hasMoreElements()) {
                        String key = (String) iter.nextElement();
                        Object val = selections.get(key);
                        sel.put(key, val);
                     }
                  }

                  bmap.put(name, box);
               }
               catch(ExpiredSheetException exSheetException) {
                  LOG.debug("Failed to initialize sandbox for viewsheet: {}", name, exSheetException);
               }
               catch(Exception ex) {
                  if(!(ex instanceof ConfirmException)) {
                     LOG.warn("Failed to initialize sandbox for viewsheet: {}", name, ex);
                  }
               }
            }
         }
         finally {
            unlockWrite();
         }
      }

      return box;
   }

   /**
    * Remove a sandbox, if the assembly is a viewsheet, the inner viewsheet
    * sandbox will also be removed.
    */
   public void removeSandbox(String cmd) {
      ViewsheetSandbox box = bmap.remove(cmd);

      if(box != null) {
         Viewsheet innervs = box.vs;
         Assembly[] assemblies = innervs.getAssemblies();

         for(Assembly assembly : assemblies) {
            removeSandbox(assembly.getAbsoluteName());
         }
      }
   }

   /**
    * Reset the viewsheet sandbox.
    * @param assembly the specified assembly to reset.
    * @param clist the changed assemblies.
    * @param initing <tt>true</tt> if initing the viewsheet.
    */
   private void reset0(Assembly assembly, ChangedAssemblyList clist,
                       boolean initing) {
      if(disposed) {
         return;
      }

      String name = assembly.getAbsoluteName();
      int index = name.lastIndexOf(".");
      String vname = index < 0 ? null : name.substring(0, index);
      reset(vname, new Assembly[] {assembly}, clist, initing, false, null);
   }

   /**
    * Get the bound table assembly.
    * @param assembly the specified base table assembly.
    * @param vassembly the specified viewsheet assembly.
    * @return the bound table assembly.
    */
   public TableAssembly getBoundTable(TableAssembly assembly, String vassembly, boolean detail)
         throws Exception
   {
      return getBoundTable(assembly, vassembly, "", null);
   }

   /**
    * Get the bound table assembly.
    * @param assembly the specified base table assembly.
    * @param vassembly the specified viewsheet assembly.
    * @param suffix added to the name of the copy, so that it doesn't replace the assembly's own.
    * @param comparison the date comparison to limit the table to, null for the assembly's own.
    * @return the bound table assembly.
    */
   TableAssembly getBoundTable(TableAssembly assembly, String vassembly, String suffix,
                               DateComparisonInfo comparison)
      throws Exception
   {
      if(assembly == null) {
         return null;
      }

      VSAssembly vobj = !vs.containsAssembly(vassembly) ? null : vs.getAssembly(vassembly);
      DynamicBindableVSAssembly dassembly = vobj instanceof DynamicBindableVSAssembly bindable ?
         bindable : null;

      return getBoundTable(assembly, vassembly, suffix, comparison,
                           dassembly == null ? null : dassembly.getTableName(),
                           dassembly == null ? null : dassembly.getPreConditionList());
   }

   /**
    * Get the bound table assembly with other conditions than the viewsheet assembly's own.
    * @param ctable the table that the conditions are on.
    * @param conds the author's conditions, null for none.
    */
   TableAssembly getBoundTable(TableAssembly assembly, String vassembly, String suffix,
                               DateComparisonInfo comparison, String ctable, ConditionList conds)
      throws Exception
   {
      if(assembly == null) {
         return null;
      }

      String tname = assembly.getName();
      String nname = getBoundTableName(tname, vassembly) + suffix;
      boolean vs_flag = tname.startsWith(Assembly.TABLE_VS);
      VSAssembly vobj = !vs.containsAssembly(vassembly) ? null : vs.getAssembly(vassembly);
      Worksheet ws = assembly.getWorksheet();

      // a mirror of a table in another worksheet reads a copy of that table in this worksheet
      if(vs_flag && vobj instanceof DynamicBindableVSAssembly &&
         assembly instanceof MirrorTableAssembly)
      {
         MirrorTableAssembly mirror = (MirrorTableAssembly) assembly;
         Worksheet bws = mirror.getWorksheet();
         TableAssembly target = (TableAssembly) bws.getAssembly(mirror.getAssemblyName());

         if(ws != bws) {
            target = (TableAssembly) target.clone();
            ws.addAssembly(target);
         }
      }

      TableAssembly ntable = copyBoundTable(assembly, nname);
      // keep Viewsheet.resetWS() off the copy the query runs on (77915)
      ntable.setProperty(Viewsheet.VS_BOUND_TABLE, "true");

      // The pre conditions and the date comparison of the assembly go on the per-assembly copy.
      // Writing them on the shared worksheet table made the first assembly that reached the
      // table decide the conditions of every later assembly bound to it (83276).
      if(conds != null && !conds.isEmpty()) {
         ColumnSelection cols = ntable.getColumnSelection(false);
         addConditionCalcToColumn(ntable, ctable, conds);
         conds = VSUtil.normalizeConditionList(cols, conds);
         conds.replaceVariables(getInputValues());
         ConditionListWrapper pwrapper = ntable.getPreRuntimeConditionList();

         if(pwrapper != null && !pwrapper.isEmpty()) {
            List<ConditionList> list = new ArrayList<>();
            list.add(pwrapper.getConditionList());
            list.add(conds);
            conds = ConditionUtil.mergeConditionList(list, JunctionOperator.AND);
         }

         ntable.setPreRuntimeConditionList(conds);
      }

      if(vobj instanceof DynamicBindableVSAssembly) {
         appendDateComparisonConditions(vassembly, ntable, comparison);
      }

      ws.addAssembly(ntable);
      applyAllRows(ntable, vobj, ws);
      MVManager mgr = MVManager.getManager();

      // strip off the prefix VS_
      if(vs_flag) {
         tname = tname.substring(Assembly.TABLE_VS.length());
      }

      // strip off the prefix S_
      if(tname.startsWith(Assembly.SELECTION)) {
         tname = tname.substring(Assembly.SELECTION.length());
      }

      if(isMVEnabled()) {
         try {
            RuntimeMV rmv = mgr.findRuntimeMV(entry, vs, vassembly, tname,
                                              (XPrincipal) user, this, isRuntime());
            ntable.setRuntimeMV(rmv);

            // apply mv for subquery
            if(rmv != null) {
               applySubQueryMV(entry, vs, ntable, ntable, (XPrincipal) user);
            }
         }
         // for on-demand MV
         catch(ConfirmException ex) {
            // ignore for exporting. The export format is not set during the pre-export refresh
            // of the viewer export and is null for a snapshot export (#83262), so the refresh
            // flag also counts.
            if(exportFormat == null && !isExportRefresh()) {
               throw ex;
            }
         }
      }

      return ntable;
   }

   /**
    * Apply the "Include all rows" option of a table or crosstab to the logical model table its
    * query runs on. The base bound table is shared by every assembly bound to the same source,
    * so the copy of it that carries the option is private to this assembly's query.
    *
    * @param ntable the bound copy of the viewsheet table the query of the assembly runs on.
    * @param vobj   the viewsheet assembly the query is for.
    * @param ws     the worksheet of the table.
    */
   static void applyAllRows(TableAssembly ntable, VSAssembly vobj, Worksheet ws) {
      if(!(vobj != null && vobj.getVSAssemblyInfo() instanceof TableDataVSAssemblyInfo tinfo) ||
         !(ntable instanceof MirrorTableAssembly mirror))
      {
         return;
      }

      List<String> allRows = tinfo.getAllRows();

      if(allRows.isEmpty()) {
         return;
      }

      // The mirrors and the bound table under this assembly's own copy are shared by every
      // query on the viewsheet, which change them in place under the worksheet lock
      // (VSAQuery.getVSTableAssembly, 77867), so the chain is read and copied under it, as
      // copyBoundTable does.
      synchronized(ws) {
         if(BoundTableAssembly.findLogicalModelTable(mirror) == null) {
            return;
         }

         // the bound table sits under however many mirrors the viewsheet and the worksheet
         // wrapped it in, so the whole chain is copied down to the bound table
         TableAssembly inner = copyWithAllRows(mirror.getTableAssembly(), allRows, ws,
                                               ntable.getName() + "A");
         mirror.setTableAssemblies(new TableAssembly[] { inner });
      }
   }

   /**
    * Copy a table and every mirror between it and its logical model bound table, the bound copy
    * carrying the option. The caller holds the worksheet lock.
    *
    * @return the copy of {@code table}, in {@code ws}.
    */
   private static TableAssembly copyWithAllRows(TableAssembly table, List<String> allRows,
                                                Worksheet ws, String name)
   {
      TableAssembly copy = (TableAssembly) table.copyAssembly(name);

      if(copy instanceof BoundTableAssembly bound) {
         bound.setAllRows(allRows);
      }
      else {
         MirrorTableAssembly mirror = (MirrorTableAssembly) copy;
         mirror.setTableAssemblies(new TableAssembly[] {
            copyWithAllRows(((MirrorTableAssembly) table).getTableAssembly(), allRows, ws,
                            name + "A") });
      }

      copy.setProperty(Viewsheet.VS_BOUND_TABLE, "true");
      ws.addAssembly(copy);
      return copy;
   }

   /**
    * Copy the viewsheet table a query binds to.
    * @param assembly the viewsheet table in the worksheet.
    * @param name the name of the copy.
    */
   static TableAssembly copyBoundTable(TableAssembly assembly, String name) {
      Worksheet ws = assembly.getWorksheet();

      if(ws == null) {
         return (TableAssembly) assembly.copyAssembly(name);
      }

      // the copy reads the base table, which concurrent queries change in place under the
      // worksheet lock (VSAQuery.getVSTableAssembly, 77867)
      synchronized(ws) {
         return (TableAssembly) assembly.copyAssembly(name);
      }
   }

   /**
    * Append the date comparison condition to target table.
    * @param vassembly viewsheet assembly name.
    * @param target the table to be appended conditions.
    */
   public void appendDateComparisonConditions(String vassembly, TableAssembly target) {
      appendDateComparisonConditions(vassembly, target, null);
   }

   /**
    * Append the date comparison condition to target table.
    * @param vassembly viewsheet assembly name.
    * @param target the table to be appended conditions.
    * @param comparison the date comparison, null for the assembly's own.
    */
   void appendDateComparisonConditions(String vassembly, TableAssembly target,
                                       DateComparisonInfo comparison)
   {
      if(vs == null || Tool.isEmptyString(vassembly) || target == null) {
         return;
      }

      ConditionList dateComparisonConds = comparison == null ?
         getDateComparisonConditions(vassembly) :
         comparison.getDateComparisonConditions(getDateComparisonRef(vs.getAssembly(vassembly)));

      if(dateComparisonConds != null && !dateComparisonConds.isEmpty()) {
         List<ConditionList> list = new ArrayList<>();

         if(target.getPreRuntimeConditionList() != null &&
            target.getPreRuntimeConditionList().getConditionList() != null)
         {
            list.add(target.getPreRuntimeConditionList().getConditionList());
            list.add(dateComparisonConds);
            target.setPreRuntimeConditionList(
               ConditionUtil.mergeConditionList(list, JunctionOperator.AND));
         }
         else {
            target.setPreRuntimeConditionList(dateComparisonConds);
         }
      }
   }

   public ConditionList getDateComparisonConditions(String vassembly) {
      if(vs == null || Tool.isEmptyString(vassembly)) {
         return new ConditionList();
      }

      VSAssembly vobj = vs.getAssembly(vassembly);

      if(vobj == null) {
         return new ConditionList();
      }

      return getDateComparisonConditions(vobj.getVSAssemblyInfo());
   }

   private ConditionList getDateComparisonConditions(VSAssemblyInfo vsAssemblyInfo) {
      if(!(vsAssemblyInfo instanceof DateCompareAbleAssemblyInfo)) {
         return null;
      }

      DateCompareAbleAssemblyInfo info = (DateCompareAbleAssemblyInfo) vsAssemblyInfo;
      DateComparisonInfo dateComparisonInfo = DateComparisonUtil.getDateComparison(info, vs);

      // getDateComparison() may return null if DC hasn't been applied to the runtime chart
      // state yet (the initial worksheet-table setup call happens before ChartDcProcessor
      // runs). Fall back to the assembly's raw DC info only when DC is genuinely enabled
      // and the assembly does not share another assembly's DC. A sharer's own DC is a stale
      // snapshot of the source, so a sharer whose share doesn't resolve gets no DC conditions,
      // matching the chart render which also resolves to no DC.
      if(dateComparisonInfo == null) {
         boolean dcEnabled = !(info instanceof DataVSAssemblyInfo) ||
            ((DataVSAssemblyInfo) info).isDateComparisonEnabled();
         boolean shared = !Tool.isEmptyString(info.getComparisonShareFrom());

         if(dcEnabled && !shared) {
            dateComparisonInfo = info.getDateComparisonInfo();

            // an invalid comparison is kept on the assembly but must not produce conditions
            if(dateComparisonInfo != null && dateComparisonInfo.invalid()) {
               dateComparisonInfo = null;
            }
         }
      }

      if(dateComparisonInfo == null) {
         return null;
      }

      return dateComparisonInfo.getDateComparisonConditions(getDateComparisonRef(vsAssemblyInfo));
   }

   private static VSDataRef getDateComparisonRef(VSAssembly assembly) {
      return assembly == null ? null : getDateComparisonRef(assembly.getVSAssemblyInfo());
   }

   /**
    * Get the date field an assembly is compared by.
    */
   private static VSDataRef getDateComparisonRef(VSAssemblyInfo vsAssemblyInfo) {
      if(!(vsAssemblyInfo instanceof DateCompareAbleAssemblyInfo info)) {
         return null;
      }

      VSDataRef dcRef = info.getDateComparisonRef();

      // dateComparisonRef is only set by ChartDcProcessor.process() during chart execution.
      // For the early worksheet-table setup call, derive the date ref from the chart's
      // design fields, using the same axis-aggregate logic as ChartDcProcessor.
      if(dcRef == null && vsAssemblyInfo instanceof ChartVSAssemblyInfo) {
         VSChartInfo cinfo = ((ChartVSAssemblyInfo) vsAssemblyInfo).getVSChartInfo();

         if(cinfo != null) {
            // Use the shared utility to match ChartDcProcessor.getComparisonDateRef() logic.
            DataRef found = DateComparisonUtil.findDcDateRef(cinfo.getXFields(), cinfo.getYFields());

            if(found instanceof VSDataRef) {
               dcRef = (VSDataRef) found;
            }
         }
      }

      return dcRef;
   }

   /**
    * Apply mv for sub query.
    */
   private void applySubQueryMV(AssetEntry entry, Viewsheet vs,
                                TableAssembly ptable, TableAssembly table,
                                XPrincipal user)
   {
      if(entry == null || vs == null || table == null) {
         return;
      }

      ConditionListWrapper wrapper = table.getPreConditionList();
      applySubQueryMV(entry, vs, ptable, table, wrapper, user);
      wrapper = table.getPostConditionList();
      applySubQueryMV(entry, vs, ptable, table, wrapper, user);

      if(table instanceof ComposedTableAssembly) {
         TableAssembly[] stables =
            ((ComposedTableAssembly) table).getTableAssemblies(false);

         for(TableAssembly stable : stables) {
            applySubQueryMV(entry, vs, ptable, stable, user);
         }
      }
   }

   private void applySubQueryMV(AssetEntry entry, Viewsheet vs,
                                TableAssembly ptable, TableAssembly table,
                                ConditionListWrapper wrapper, XPrincipal user)
   {
      if(wrapper == null || wrapper.isEmpty()) {
         return;
      }

      ConditionList conds = wrapper.getConditionList();
      Worksheet ws = vs.getBaseWorksheet();

      if(ws == null) {
         return;
      }

      for(int i = 0; i < conds.getSize(); i += 2) {
         ConditionItem citem = conds.getConditionItem(i);
         XCondition cond = citem.getXCondition();

         if(!(cond instanceof AssetCondition)) {
            continue;
         }

         AssetCondition acnd = (AssetCondition) cond;
         SubQueryValue val = acnd.getSubQueryValue();

         if(val == null) {
            continue;
         }

         String query = val.getQuery();
         TableAssembly stable = query == null ? null : (TableAssembly) ws.getAssembly(query);

         if(stable == null || stable.getRuntimeMV() != null) {
            continue;
         }

         MVManager mgr = MVManager.getManager();

         try {
            RuntimeMV mv = mgr.findRuntimeMV(entry, vs, "", query, user, this,
                                             isRuntime(), true);
            stable.setRuntimeMV(mv);
         }
         catch(Exception ex) {
            // ignore it
         }

         applySubQueryMV(entry, vs, ptable, stable, user);
      }
   }

   /**
    * Check if use materialized view.
    * @param detail true if detailed data.
    */
   public boolean isMVEnabled(boolean detail) {
      return isMVEnabled() &&
         (!detail || "true".equals(SreeEnv.getProperty("mv.detail.data")));
   }

   /**
    * Check if use materialized view.
    */
   public boolean isMVEnabled() {
      return needMV() && !isMVDisabled();
   }

   private boolean needMV() {
      ViewsheetInfo vinfo = getViewsheet().getViewsheetInfo();
      return isRuntime() || !vinfo.isMetadata();
   }

   /**
    * Set whether to disable MV processing.
    */
   public void setMVDisabled(boolean flag) {
      synchronized(mvLock) {
         mvDisabled = flag;
      }
   }

   /**
    * Check whether the mv processing is disabled.
    */
   public boolean isMVDisabled() {
      synchronized(mvLock) {
         return mvDisabled;
      }
   }

   /**
    * Get the next table name.
    * @param base the specified base name.
    * @param vassembly the specified viewsheet assembly.
    * @return the next table name.
    */
   String getBoundTableName(String base, String vassembly) {
      if(base.startsWith(Assembly.TABLE_VS)) {
         base = base.substring(Assembly.TABLE_VS.length());
      }

      int length = vassembly.length();

      if(length > 5) {
         vassembly = vassembly.substring(length - 5);
      }

      String name = Assembly.TABLE_VS + 'M' + base;

      if(!name.endsWith("_" + vassembly)) {
         name += "_" + vassembly;
      }

      return name;
   }

   /**
    * Resolve the quick range token of every Date field calendar and write the dates (Bug
    * #85437). This is the first step of every reset (open, refresh, schedule run, export), so
    * the dates are in place before the onLoad script and before the selections are applied; a
    * script that writes selectedObjects afterwards wins and clears the token. The Min/Max
    * clamp is applied by the range refresh of the same reset (CalendarVSAQuery).
    */
   private void resolveQuickRanges(Assembly[] arr) {
      for(Assembly assembly : arr) {
         if(assembly instanceof CalendarVSAssembly calendar) {
            try {
               calendar.resolveQuickRange();
            }
            catch(Exception ex) {
               LOG.warn("Failed to resolve the quick range of calendar: {}", calendar.getName(), ex);
            }
         }
      }
   }

   /**
    * Run the scripts of the Date field calendars before the selections are applied. executeView()
    * runs them only afterwards, so a script that changes the fiscal year start or a quick range
    * would change the dates the calendar shows but not the condition of the tables. The script
    * may derive the dates from data, so the selections are applied to the tables and the outputs
    * computed first, for it to read what it will read in executeView().
    *
    * @return <tt>false</tt> if the viewsheet was cancelled.
    */
   private boolean executeDateFieldScripts(Assembly[] arr, long ts) {
      for(Assembly assembly : arr) {
         if(assembly instanceof CalendarVSAssembly calendar && hasDateFieldScript(calendar)) {
            try {
               Set<String> tables = applySelectionsToTables0(Arrays.stream(arr)
                  .filter(a -> a instanceof SelectionVSAssembly)
                  .map(a -> (SelectionVSAssembly) a).collect(Collectors.toList()));

               try {
                  executeOutputsForScript(arr);
                  executeScript(calendar);
               }
               finally {
                  // the script may have changed the selection, don't keep what was read
                  resetTableData(tables);
               }
            }
            catch(LockRestoreException ex) {
               // the sandbox lock the caller holds was lost, don't go on as if it were held (77153)
               throw ex;
            }
            catch(Exception ex) {
               if(isCancelled(ts)) {
                  LOG.debug("Viewsheet cancelled: {}", calendar.getName(), ex);
                  return false;
               }

               // the rest of the reset runs the queries and the script again and reports failures
               LOG.debug("Failed to run the script of calendar: {}", calendar.getName(), ex);
            }

            if(isCancelled(ts)) {
               return false;
            }
         }
      }

      return true;
   }

   /**
    * Run the Date field scripts if one of the changed assemblies is a scripted Date field, so
    * that the tables are filtered by the range its script sets, as they are on a reset. The
    * change is processed even if a newer one cancels the queries here, as nothing else would
    * process it.
    */
   private void executeDateFieldScripts(Collection<String> changed) {
      boolean scripted = changed.stream()
         .map(vs::getAssembly)
         .anyMatch(a -> a instanceof CalendarVSAssembly calendar && hasDateFieldScript(calendar));

      if(scripted) {
         executeDateFieldScripts(vs.getAssemblies(), System.currentTimeMillis());
      }
   }

   private void executeOutputsForScript(Assembly[] arr) {
      for(Assembly assembly : arr) {
         try {
            executeOutput(assembly.getAssemblyEntry());
         }
         catch(LockRestoreException ex) {
            throw ex;
         }
         catch(Exception ex) {
            // one failed output must not keep the script from running
            LOG.debug("Failed to execute output query: {}", assembly.getName(), ex);
         }
      }
   }

   private boolean hasDateFieldScript(CalendarVSAssembly calendar) {
      CalendarVSAssemblyInfo info = (CalendarVSAssemblyInfo) calendar.getVSAssemblyInfo();
      String script = info.getScript();
      return info.isDateField() && info.isScriptEnabled() && script != null && !script.isEmpty();
   }

   /**
    * Re-initialize everything.
    */
   public void resetAll(ChangedAssemblyList clist) {
      lastOnInit = "";
      processOnInit();
      reset(null, vs.getAssemblies(), clist, true, true, null);
   }

   /**
    * Force init script to run on next refresh
    */
   public void clearInit() {
      lastOnInit = "";
   }

   /**
    * Initialize the runtime so the same variables for worksheet runtime
    * would be available for MV creation.
    */
   public void prepareMVCreation() {
      lastOnInit = "";
      processOnInit();

      try {
         processOnLoad(new ChangedAssemblyList(), false);
      }
      catch(Exception ex) {
         LOG.warn("Failed to process onLoad script for MV: " + ex, ex);
      }
   }

   /**
    * Reset the viewsheet sandbox.
    * @param clist the changed assemblies.
    */
   public void reset(ChangedAssemblyList clist) {
      reset(null, vs.getAssemblies(), clist, true, false, null);
   }

   /**
    * Reset the viewsheet sandbox.
    * @param arr the specified assemblies to reset.
    * @param clist the changed assemblies.
    * @param initing <tt>true</tt> if initing the viewsheet.
    * @param doOnLoad true to execute onLoad after resetting assemblies
    * but before executing view (scripts).
    * @param scopied the set contains the names of the selection assemblies
    * whose selections are copied from another viewsheet. Here we should start
    * to process selection from these selections.
    */
   public void reset(String vname, Assembly[] arr, ChangedAssemblyList clist,
                     boolean initing, boolean doOnLoad, Set<String> scopied)
   {
      reset(vname, arr, clist, initing, doOnLoad, scopied, false);
   }

   /**
    * Reset the viewsheet sandbox.
    * @param arr the specified assemblies to reset.
    * @param clist the changed assemblies.
    * @param initing <tt>true</tt> if initing the viewsheet.
    * @param doOnLoad true to execute onLoad after resetting assemblies
    * but before executing view (scripts).
    * @param scopied the set contains the names of the selection assemblies
    * whose selections are copied from another viewsheet. Here we should start
    * to process selection from these selections.
    * @param toggleMaxMode the toggle max/normal mode status.
    */
   public void reset(String vname, Assembly[] arr, ChangedAssemblyList clist,
                     boolean initing, boolean doOnLoad, Set<String> scopied, boolean toggleMaxMode)
   {
      // the dependencies of the assemblies are looked up from an index during the reset
      vs.beginDependencyScope();

      try {
         reset0(vname, arr, clist, initing, doOnLoad, scopied, toggleMaxMode);
      }
      finally {
         vs.endDependencyScope();
      }
   }

   private void reset0(String vname, Assembly[] arr, ChangedAssemblyList clist,
                       boolean initing, boolean doOnLoad, Set<String> scopied,
                       boolean toggleMaxMode)
   {
      long ts = System.currentTimeMillis();

      if(initing && wbox != null) {
         wbox.resetTableLens();
      }

      if(vname != null) {
         ViewsheetSandbox box = getSandbox(vname);

         if(box != null) {
            box.reset(null, arr, clist, initing, doOnLoad, null, toggleMaxMode);
            return;
         }
      }

      if(scopied == null) {
         scopied = new HashSet<>();
      }

      // get the current sheet name for debugging
      if(vname == null) {
         vname = getSheetName();
      }

      Tool.mergeSort(arr, new SelectionComparator(getViewsheet(), scopied));
      resolveQuickRanges(arr);
      List<Assembly> roots = new ArrayList<>();

      for(int i = 0; i < arr.length; i++) {
         AssemblyEntry entry = arr[i].getAssemblyEntry();

         if(arr[i] instanceof EmbeddedTableVSAssembly) {
            try {
               outputDataChanged(entry, clist, false, initing);
            }
            catch(Exception ex) {
               if(!(ex instanceof ConfirmException)) {
                  if(LOG.isDebugEnabled()) {
                     LOG.warn("Failed to process a data changed event on viewsheet: {}, {}",
                              vname, entry.getName(), ex);
                  }
                  else {
                     LOG.warn("Failed to process a data changed event on viewsheet: {}, {} reason: {}",
                              vname, entry.getName(), ex.getMessage());
                  }
               }

               List<Exception> exs = WorksheetService.ASSET_EXCEPTIONS.get();

               if(ex instanceof ConfirmDataException && entry != null) {
                  ConfirmDataException cex = (ConfirmDataException) ex;
                  cex.setName(entry.getAbsoluteName());
               }

               if(exs != null) {
                  exs.add(ex);
               }
            }
         }

         boolean root = isRootVSAssembly(arr[i]);

         if(root) {
            roots.add(arr[i]);
         }
      }

      // sort by dependency so value (e.g. input assembly selectedObject) used by
      // another assembly is available. (60791)
      Tool.mergeSort(roots, new DependencyComparator(vs, true));
      Assembly[] rarr = roots.toArray(new Assembly[0]);

      // 1. update root assembly, so that we can shrink worksheet
      // for logical model based Viewsheet properly. Only after update assembly,
      // could we get bound data refs from a VSAssembly
      for(int i = 0; i < rarr.length; i++) {
         AssemblyEntry entry = arr[i].getAssemblyEntry();

         try {
            if(entry.isVSAssembly()) {
               if(Thread.currentThread() instanceof GroupedThread) {
                  ((GroupedThread) Thread.currentThread())
                     .addRecord(LogContext.ASSEMBLY, entry.getAbsoluteName());
               }

               updateAssembly((VSAssembly) rarr[i]);
            }
         }
         catch(ConfirmException | ScriptException ex) {
            // ignore
         }
         catch(LockRestoreException ex) {
            // the sandbox lock the caller holds was lost, don't go on as if it were held (77153)
            throw ex;
         }
         catch(Exception ex) {
            if(isCancelled(ts)) {
               LOG.debug("Viewsheet cancelled: {}, {}", vname, entry.getName(), ex);
               return;
            }
            else if(LOG.isDebugEnabled()) {
               LOG.warn("Failed to update assembly on viewsheet: {}, {}",
                        vname, entry.getName(), ex);
            }
            else {
               LOG.warn("Failed to update assembly on viewsheet: {}, {} reason: {}",
                        vname, entry.getName(), ex.getMessage());
            }
         }
      }

      Map<AssemblyEntry, Set<AssemblyRef>> scriptDependencies = vs.getScriptDependings();

      // 2. reset root assembly
      for(int i = 0; i < rarr.length; i++) {
         resetAssembly(rarr[i], clist, initing, true, toggleMaxMode, scriptDependencies);
      }

      // 3. reset the others
      for(int i = 0; i < arr.length; i++) {
         AssemblyEntry entry = arr[i].getAssemblyEntry();
         boolean reset = !clist.contains(entry);

         if(reset) {
            // reset but ignore output query. The output query will be
            // executed after processSelections() so the filter conditions
            // will be set
            boolean execOutput = false;
            resetAssembly(arr[i], clist, initing, execOutput, toggleMaxMode, scriptDependencies);
         }
      }

      // make sure onInit is called. processOnInit ensures it's only run once. (57908)
      processOnInit();

      // process onLoad after reset and before the elements are processed
      if(doOnLoad) {
         VariableTable ovars = getVariableTable().clone();

         try {
            // a saved selection is not applied to the tables until processSelections() below,
            // apply it now so the onLoad script reads the filtered data (#79367)
            applySelectionsToTables(Arrays.stream(arr)
               .filter(a -> a instanceof SelectionVSAssembly)
               .map(a -> (SelectionVSAssembly) a).collect(Collectors.toList()));

            if(hasOnLoadScript()) {
               resetScriptable();
            }

            processOnLoad(clist, true);

            // if variable is changed in onLoad, the variable may impact the result of
            // output assembly (62818). since the query is already executed in
            // reset() -> resetAssembly() -> inputDataChanged() -> executeOutput(),
            // so execute them again to make sure the output reflect new parameter.
            if(!ovars.equals(getVariableTable())) {
               for(Assembly assembly : arr) {
                  try {
                     executeOutput(assembly.getAssemblyEntry());
                  }
                  catch(CancelledException ex) {
                     if(!isCancelledCard(assembly.getAssemblyEntry(), ex)) {
                        throw ex;
                     }

                     LOG.debug("The query of the card {} was cancelled", assembly.getName(), ex);
                  }
               }
            }
         }
         catch(Exception ex) {
            if(!(ex instanceof ConfirmException)) {
               if(isCancelled(ts)) {
                  LOG.debug("Viewsheet cancelled: {}, {}", vname, entry.getName(), ex);
                  return;
               }
               else if(LOG.isDebugEnabled()) {
                  LOG.warn("Failed to process onLoad script: {}", vname, ex);
               }
               else {
                  LOG.warn("Failed to process onLoad script: {}, reason: {}",
                           vname, ex.getMessage());
               }

            }

            List<Exception> exs = WorksheetService.ASSET_EXCEPTIONS.get();

            if(exs != null) {
               exs.add(ex);
            }
         }
      }

      // the script of a Date field may change its selection (Bug #85489)
      if(!executeDateFieldScripts(arr, ts)) {
         return;
      }

      // a bookmark/state restore may have left a tab-bar reposition owed (Bug #76927).
      // Apply it now that onInit/onLoad have had their chance to consume the flag through
      // TabVSAScriptable, and before processSelections() starts dispatching assemblies to the
      // client (its ReadyListener marks them processed, so the refresh's final pass skips them).
      // A per-object tab script running later in executeView() sees the flag cleared and the
      // value already matching, so it won't reposition a second time.
      if(isRuntime()) {
         TabVSAssemblyInfo.syncPendingBottomTabsPositions(vs);
      }

      boolean processSelectionsFailed = false;

      // process selection and associations
      try {
         processSelections(null, clist, false, initing, scopied);
      }
      catch(Exception ex) {
         if(!(ex instanceof ConfirmException)) {
            processSelectionsFailed = true;

            if(isCancelled(ts)) {
               processSelectionsFailed = false;
               LOG.debug("Viewsheet cancelled: {}, {}", vname, entry.getName(), ex);
               return;
            }
            else if(LOG.isDebugEnabled()) {
               LOG.warn("Failed to process selections on viewsheet: {}", vname, ex);
            }
            else {
               LOG.warn("Failed to process selections on viewsheet: {}, reason: {}",
                        vname, ex.getMessage());
            }

            // export and alert sandboxes carry the flag as Boolean.TRUE (Bug #78494)
            if(XSessionManager.isScheduler(getVariableTable())) {
               throw new RuntimeException("Failure while processing viewsheet",ex);
            }
         }
         // make sure confirm exception (mv on-demand) is passed along (48347)
         else {
            WorksheetService.ASSET_EXCEPTIONS.set(new ArrayList<>());
         }

         List<Exception> exs = WorksheetService.ASSET_EXCEPTIONS.get();

         if(exs != null) {
            exs.add(ex);
         }
      }

      // processSelections() above may have changed condition so cached data in dmap should
      // not be reused. could check for dependency to be more precise in the future. (61427)
      for(AssemblyEntry dataEntry : clist.getDataList()) {
         resetDataMap(dataEntry.getName());
         // a script or text expression run in reset before processSelections() cached the
         // table it read in the assembly's scriptable, drop it so later reads see the data
         // filtered by the saved selections (82168)
         clearScriptableCache(dataEntry.getName());
      }

      List<AssemblyEntry> processedList = clist.getProcessedList();
      Map<TabVSAssembly, List<AssemblyEntry>> containerMap = new HashMap<>();
      Map<TabVSAssembly, String> tabOldSelected = new HashMap<>();

      if(processedList != null) {
         for(AssemblyEntry entry : processedList) {
            Assembly processedAssebmly = vs.getAssembly(entry);

            if(!(processedAssebmly instanceof VSAssembly)) {
               continue;
            }

            VSAssembly processedVsAssebmly = (VSAssembly) processedAssebmly;
            TabVSAssembly tabContainer = VSUtil.getTabContainer(processedVsAssebmly);

            if(tabContainer == null) {
               continue;
            }

            if(tabOldSelected.get(tabContainer) == null) {
               tabOldSelected.put(tabContainer, tabContainer.getSelected());
            }

            containerMap.computeIfAbsent(tabContainer, k -> new ArrayList<>()).add(entry);
         }
      }

      // execute output assembly, see comments above
      for(int i = 0; i < arr.length; i++) {
         AssemblyEntry entry = arr[i].getAssemblyEntry();
         // bug #62305, if the call to processSelections() failed for some reason, the assembly
         // may not have been executed. Force it to be executed here in that case to ensure that
         // protected data from what was saved at design time in the case of a VPM or additional
         // connections.
         boolean reset = processSelectionsFailed || !clist.contains(entry);

         if(reset) {
            try {
               executeOutput(entry);
            }
            catch(Exception ex) {
               if(isCancelledCard(entry, ex)) {
                  LOG.debug("The query of the card {} was cancelled", entry.getName(), ex);
                  continue;
               }

               if(!(ex instanceof ConfirmException)) {
                  if(isCancelled(ts)) {
                     LOG.debug("Viewsheet cancelled: {}, {}", vname, entry.getName(), ex);
                     return;
                  }
                  else if(LOG.isDebugEnabled()) {
                     LOG.warn("Failed to execute output query: {}, {}", vname, entry.getName(), ex);
                  }
                  else {
                     LOG.warn("Failed to execute output query: {}, {} reason: {}",
                              vname, entry.getName(), ex.getMessage());
                  }
               }

               List<Exception> exs = WorksheetService.ASSET_EXCEPTIONS.get();

               if(exs != null) {
                  exs.add(ex);
               }
            }
         }
      }

      for(int i = 0; i < arr.length; i++) {
         AssemblyEntry entry = arr[i].getAssemblyEntry();

         if(entry.isVSAssembly()) {
            try {
               viewChanged(entry, clist, false, initing, true);
            }
            catch(Exception ex) {
               if(!(ex instanceof ConfirmException)) {
                  if(isCancelled(ts)) {
                     LOG.debug("Viewsheet cancelled: {}, {}", vname, entry.getName(), ex);
                     return;
                  }
                  else if(LOG.isDebugEnabled()) {
                     LOG.warn("Failed to process view changed event on: {}, {}",
                              vname, entry.getName(), ex);
                  }
                  else {
                     LOG.warn("Failed to process view changed event on: {}, {} reason: {}",
                              vname, entry.getName(), ex.getMessage());
                  }
               }

               List<Exception> exs = WorksheetService.ASSET_EXCEPTIONS.get();

               if(exs != null) {
                  exs.add(ex);
               }
            }
         }
      }

      List vlist = clist.getViewList();
      List<Assembly> currentSelections = new ArrayList<>();
      List<String> thisParameterScriptAssemblies = new ArrayList<>();

      // when reset assemblies, execute view here?
      for(int i = 0; i < vlist.size(); i++) {
         AssemblyEntry entry = (AssemblyEntry) vlist.get(i);

         if(entry.isVSAssembly()) {
            try {
               VSAssemblyInfo info = (VSAssemblyInfo) vs.getAssembly(entry.getAbsoluteName()).getInfo();

               //  If the assembly script was executed earlier before the viewsheet's onInit
               //  do not execute it again
               if(!(info.isScriptEnabled() && info.getScript() != null &&
                  info.getScript().contains("thisParameter")))
               {
                  executeView(entry.getName(), false, initing);
               }
               else {
                  // Bug #72320: embedded viewsheet (ViewsheetVSAssemblyInfo) scripts that use
                  // thisParameter must also be executed and deferred, like non-embedded assemblies,
                  // so parameter values propagate correctly from parent to embedded viewsheet.
                  executeView(entry.getName(), false, initing);
                  thisParameterScriptAssemblies.add(entry.getName());
               }

               Assembly assembly = vs.getAssembly(entry);

               if(assembly.getAssemblyType() == Viewsheet.CURRENTSELECTION_ASSET) {
                  currentSelections.add(assembly);
               }

               // refresh the assembly when tab container selected is changed by script.
               if(assembly instanceof TabVSAssembly && processedList != null) {
                  TabVSAssembly tabVSAssembly = (TabVSAssembly) assembly;

                  if(containerMap.get(tabVSAssembly) != null &&
                     !Tool.equals(tabOldSelected.get(assembly), tabVSAssembly.getSelected()))
                  {
                     processedList.removeAll(containerMap.get(tabVSAssembly));
                  }
               }
            }
            catch(Exception ex) {
               if(!(ex instanceof ConfirmException)) {
                  if(isCancelled(ts)) {
                     LOG.debug("Viewsheet cancelled: {}, {}", vname, entry.getName(), ex);
                     return;
                  }
                  else if(LOG.isDebugEnabled()) {
                     LOG.warn("Failed to execute view on: {}, {}", vname, entry.getName(), ex);
                  }
                  else {
                     String msg = ex.getMessage();

                     if(msg == null || msg.isEmpty()) {
                        msg = ex.toString();
                     }

                     LOG.warn("Failed to execute view on: {}, {} reason: {}",
                              vname, entry.getName(), ex.getMessage());
                  }
               }

               List<Exception> exs = WorksheetService.ASSET_EXCEPTIONS.get();

               if(ex instanceof ConfirmDataException && entry != null) {
                  ConfirmDataException cex2 = (ConfirmDataException) ex;
                  cex2.setName(entry.getAbsoluteName());
               }

               if(exs != null) {
                  exs.add(ex);
               }
            }
         }
      }

      for(Assembly currentSelection : currentSelections) {
         if(currentSelection instanceof CurrentSelectionVSAssembly) {
            ((CurrentSelectionVSAssembly) currentSelection).updateOutSelection();
         }
      }

      // when reset assemblies, reset sub viewsheets?
      Map<Assembly, ChangedAssemblyList> preReset =
         resetNestedInParallel(arr, initing, doOnLoad, toggleMaxMode);

      for(int i = 0; i < arr.length; i++) {
         if(arr[i] instanceof Viewsheet) {
            String name = arr[i].getAbsoluteName();
            Viewsheet vs = (Viewsheet) arr[i];
            // processing embedded vs here and track the changes independently since
            // there may be shared asset (e.g. data model) that are not uniquely identified
            // with full path between sub-vs. (61076)
            ChangedAssemblyList clist2 = preReset == null ? null : preReset.get(arr[i]);

            if(clist2 == null) {
               clist2 = new ChangedAssemblyList();
               reset(name, vs.getAssemblies(), clist2, initing, doOnLoad, null, toggleMaxMode);
            }

            clist2.getDataList().clear();
            Viewsheet parent = vs.getViewsheet();
            AssemblyEntry parentEntry = parent == null ? null :
               new AssemblyEntry(parent.getName(), parent.getAbsoluteName(), parent.getAssemblyType());

            // don't need to add sub entries when parent entry have already in data list,
            // else will cause refresh duplicated times which will effect performance.
            if(parentEntry == null || !clist.contains(parentEntry)) {
               AssemblyEntry entry = new AssemblyEntry(arr[i].getName(), arr[i].getAbsoluteName(),
                                                       arr[i].getAssemblyType());
               clist2.getDataList().add(entry);
            }

            // merge to main list. this may not be necessary but keep track of all changes
            // like before.
            clist.mergeCore(clist2);
            clist.mergeFilters(clist2);
         }
      }

      if(initing) {
         parametersApplied = true;
         // The flag now short-circuits the refreshVariable() guard for the rest of this
         // init cycle, so the set will never be consulted again until the next
         // resetRuntime(). Clear it eagerly to reclaim memory.
         parametersAppliedAssemblies.clear();
      }

      for(int i = 0; i < thisParameterScriptAssemblies.size(); i++) {
         String assemblyName = thisParameterScriptAssemblies.get(i);

         try {
            vset.remove(assemblyName);
            executeView(assemblyName, false, initing);
         }
         catch(Exception ex) {
            if(!(ex instanceof ConfirmException)) {
               if(isCancelled(ts)) {
                  LOG.debug("Viewsheet cancelled: {}, {}", vname, entry.getName(), ex);
                  return;
               }
               else if(LOG.isDebugEnabled()) {
                  LOG.warn("Failed to execute view on: {}, {}", vname, entry.getName(), ex);
               }
               else {
                  LOG.warn("Failed to execute view on: {}, {} reason: {}",
                           vname, entry.getName(), ex.getMessage());
               }
            }

            List<Exception> exs = WorksheetService.ASSET_EXCEPTIONS.get();

            if(ex instanceof ConfirmDataException && entry != null) {
               ConfirmDataException cex2 = (ConfirmDataException) ex;
               cex2.setName(assemblyName);
            }

            if(exs != null) {
               exs.add(ex);
            }
         }
      }
   }

   /**
    * Check if the viewsheet assembly is the root.
    * @param assembly the specified viewsheet assembly.
    * @return <tt>true</tt> if yes, <tt>false</tt> otherwise.
    */
   private boolean isRootVSAssembly(Assembly assembly) {
      Assembly[] arr =
         AssetUtil.getDependedAssemblies(vs, assembly, false, false, true);

      for(int i = 0; i < arr.length; i++) {
         if(arr[i] instanceof VSAssembly) {
            return false;
         }
      }

      return true;
   }

   /**
    * Check if the specified assembly contains brush selection.
    */
   private boolean containsBrushSelection(VSAssembly assembly) {
      if(!(assembly instanceof ChartVSAssembly)) {
         return false;
      }

      ChartVSAssembly chart = (ChartVSAssembly) assembly;
      VSSelection selection = chart.getBrushSelection();
      return selection != null && !selection.isEmpty();
   }

   // The nested viewsheets are reset in parallel. INETSOFT_PARALLEL_NESTED=false turns it off.
   private static final boolean PARALLEL_NESTED =
      !"false".equalsIgnoreCase(System.getenv("INETSOFT_PARALLEL_NESTED"));
   // the depth of the nested reset workers the current thread is in: 0 is not a worker
   private static final ThreadLocal<Integer> NESTED_WORKER = ThreadLocal.withInitial(() -> 0);
   private static final int MAX_NESTED_DEPTH = 2;
   private static volatile ThreadPool nestedPool;
   private static volatile ThreadPool nestedPool2;
   // the most tasks of one request that are given to the pool at the same time
   private static final int MAX_REQUEST_WORKERS = 4;
   // how long a request waits for its nested resets
   private static final long NESTED_RESET_TIMEOUT_MS = Long.getLong(
      "inetsoft.nestedReset.timeoutMs", 30 * 60 * 1000L);
   private static final int NESTED_THREADS = Math.max(4, Runtime.getRuntime().availableProcessors());
   private static final int NESTED_THREADS2 = Math.max(12, 2 * NESTED_THREADS);
   private static final java.util.concurrent.Semaphore NESTED_PERMITS =
      new java.util.concurrent.Semaphore(NESTED_THREADS);
   private static final java.util.concurrent.Semaphore NESTED_PERMITS2 =
      new java.util.concurrent.Semaphore(NESTED_THREADS2);

   /**
    * Get the permits of the pool at a depth. A task is only given to the pool with a permit,
    * so it starts at once, and never waits in a queue behind the tasks of another user.
    */
   private static java.util.concurrent.Semaphore getNestedPermits(int depth) {
      return depth == 0 ? NESTED_PERMITS : NESTED_PERMITS2;
   }

   /**
    * Get the pool for the workers at a depth. A worker only waits for the tasks of the next
    * level, which has its own pool, and the last level never waits for a pool task, so the
    * waits can't form a cycle.
    */
   private static ThreadPool getNestedPool(int depth) {
      if(depth == 0) {
         if(nestedPool == null) {
            synchronized(ViewsheetSandbox.class) {
               if(nestedPool == null) {
                  nestedPool = new ThreadPool(NESTED_THREADS, NESTED_THREADS, "NestedReset");
               }
            }
         }

         return nestedPool;
      }

      if(nestedPool2 == null) {
         synchronized(ViewsheetSandbox.class) {
            if(nestedPool2 == null) {
               nestedPool2 = new ThreadPool(NESTED_THREADS2, NESTED_THREADS2, "NestedReset2");
            }
         }
      }

      return nestedPool2;
   }

   /**
    * Reset the sibling embedded viewsheets concurrently. Each embedded viewsheet has its own
    * sandbox, so the resets only share the (concurrent) data cache. Returns the changed lists
    * by embedded viewsheet, or null to use the sequential path.
    * <p>
    * The sandboxes of all the embedded viewsheets are created here first, on the calling thread:
    * creating one takes the write lock of the root sandbox, which the caller may hold, and a
    * worker thread would wait for it forever. A task that finds no free thread in the pool, or
    * more tasks than {@link #MAX_REQUEST_WORKERS} are running for this request, is run by the
    * calling thread, so a busy server is not slower than the sequential reset.
    */
   private Map<Assembly, ChangedAssemblyList> resetNestedInParallel(
      Assembly[] arr, boolean initing, boolean doOnLoad, boolean toggleMaxMode)
   {
      final int depth = NESTED_WORKER.get();

      if(!PARALLEL_NESTED || depth >= MAX_NESTED_DEPTH) {
         return null;
      }

      List<Viewsheet> subs = new ArrayList<>();

      for(Assembly a : arr) {
         if(a instanceof Viewsheet) {
            subs.add((Viewsheet) a);
         }
      }

      if(subs.size() < 2) {
         return null;
      }

      for(Viewsheet sub : subs) {
         createNestedSandboxes(sub);
      }

      long t0 = System.nanoTime();
      Map<Assembly, ChangedAssemblyList> result = new IdentityHashMap<>();
      java.util.concurrent.CountDownLatch latch = new java.util.concurrent.CountDownLatch(subs.size());
      List<List<Exception>> exceptions = new ArrayList<>();
      List<List<UserMessage>> messages = new ArrayList<>();
      Throwable[] failures = new Throwable[subs.size()];
      java.util.concurrent.atomic.AtomicBoolean cancelled =
         new java.util.concurrent.atomic.AtomicBoolean(false);
      Thread parent = Thread.currentThread();
      inetsoft.web.messaging.MessageAttributes messageContext = inetsoft.web.messaging.MessageContextHolder.getMessageAttributes();
      String vsobj = XUtil.VS_ASSEMBLY.get();
      java.util.concurrent.Semaphore permits = getNestedPermits(depth);
      List<Runnable> inline = new ArrayList<>();
      int dispatched = 0;

      for(int i = 0; i < subs.size(); i++) {
         final int idx = i;
         final Viewsheet sub = subs.get(i);
         final ChangedAssemblyList cl = new ChangedAssemblyList();
         result.put(sub, cl);
         exceptions.add(null);
         messages.add(null);

         if(dispatched >= MAX_REQUEST_WORKERS || !permits.tryAcquire()) {
            inline.add(() -> {
               int old = NESTED_WORKER.get();

               try {
                  NESTED_WORKER.set(depth + 1);

                  if(!cancelled.get()) {
                     reset(sub.getAbsoluteName(), sub.getAssemblies(), cl, initing, doOnLoad,
                           null, toggleMaxMode);
                  }
               }
               catch(Throwable ex) {
                  failures[idx] = ex;
               }
               finally {
                  NESTED_WORKER.set(old);
                  latch.countDown();
               }
            });

            continue;
         }

         dispatched++;

         getNestedPool(depth).add(new ThreadPool.AbstractContextRunnable() {
            @Override
            public void run() {
               PermissionRequestScope.Handle scope = PermissionRequestScope.open();

               try {
                  NESTED_WORKER.set(depth + 1);
                  ThreadContext.inheritSession(parent);
                  XUtil.VS_ASSEMBLY.set(vsobj);
                  WorksheetService.ASSET_EXCEPTIONS.set(new ArrayList<>());
                  inetsoft.uql.asset.AssetRepository.ASSET_ERRORS.set(new ArrayList<>());
                  XUtil.QUERY_INFOS.set(new ArrayList<>());
                  CoreTool.clearUserMessage();
                  inetsoft.web.messaging.MessageContextHolder.setMessageAttributes(messageContext);

                  if(!cancelled.get()) {
                     reset(sub.getAbsoluteName(), sub.getAssemblies(), cl, initing, doOnLoad,
                           null, toggleMaxMode);
                  }
               }
               catch(Throwable ex) {
                  failures[idx] = ex;
               }
               finally {
                  synchronized(exceptions) {
                     exceptions.set(idx, WorksheetService.ASSET_EXCEPTIONS.get());
                     // handed to the requesting thread, the pool thread keeps none of them
                     messages.set(idx, CoreTool.drainUserMessages());
                  }

                  scope.close();
                  ThreadContext.releaseSession();
                  NESTED_WORKER.set(0);
                  WorksheetService.ASSET_EXCEPTIONS.set(new ArrayList<>());
                  inetsoft.uql.asset.AssetRepository.ASSET_ERRORS.set(new ArrayList<>());
                  XUtil.QUERY_INFOS.set(new ArrayList<>());
                  XUtil.VS_ASSEMBLY.set(null);
                  inetsoft.web.messaging.MessageContextHolder.setMessageAttributes(null);
                  permits.release();
                  latch.countDown();
               }
            }
         });
      }

      // this thread does its share while the workers run
      for(Runnable task : inline) {
         task.run();
      }

      boolean interrupted = false;
      boolean timedOut = false;
      long deadline = System.nanoTime() + NESTED_RESET_TIMEOUT_MS * 1_000_000L;

      while(true) {
         try {
            long left = deadline - System.nanoTime();

            if(left <= 0) {
               timedOut = true;
               cancelled.set(true);
               break;
            }

            if(latch.await(Math.min(left, 120_000_000_000L),
                           java.util.concurrent.TimeUnit.NANOSECONDS))
            {
               break;
            }

            LOG.warn("Nested viewsheet reset still running after 120s");
         }
         catch(InterruptedException ex) {
            interrupted = true;
            cancelled.set(true);
            break;
         }
      }

      if(interrupted) {
         Thread.currentThread().interrupt();
      }

      if(timedOut || interrupted) {
         // the workers that have not started skip their reset, the ones that did are left to
         // finish on their own
         throw new RuntimeException(
            "Nested viewsheet reset " + (timedOut ? "timed out after " + NESTED_RESET_TIMEOUT_MS +
               " ms" : "was interrupted"));
      }

      List<Exception> mine = WorksheetService.ASSET_EXCEPTIONS.get();

      synchronized(exceptions) {
         for(List<Exception> list : exceptions) {
            if(list != null && mine != null) {
               mine.addAll(list);
            }
         }

         for(List<UserMessage> list : messages) {
            CoreTool.restoreUserMessages(list);
         }
      }

      // a script in a worker may have changed the principal, which only the worker's scope saw
      PermissionRequestScope.invalidateAll();

      for(Throwable t : failures) {
         if(t != null) {
            LOG.warn("Failed to reset nested viewsheet in parallel", t);

            if(t instanceof RuntimeException) {
               throw (RuntimeException) t;
            }
            else if(t instanceof Error) {
               throw (Error) t;
            }

            throw new RuntimeException(t);
         }
      }

      LOG.debug("Parallel nested reset of {} viewsheets took {} ms", subs.size(),
                (System.nanoTime() - t0) / 1_000_000);
      return result;
   }

   /**
    * Create the sandboxes of the viewsheets embedded in a viewsheet, at every depth.
    */
   private void createNestedSandboxes(Viewsheet vs) {
      getSandbox(vs.getAbsoluteName());

      for(Assembly a : vs.getAssemblies()) {
         if(a instanceof Viewsheet) {
            createNestedSandboxes((Viewsheet) a);
         }
      }
   }

   /**
    * Reset an assembly.
    * @param assembly the specified assembly to reset.
    * @param clist the specified changed assembly list.
    * @param initing true if initing.
    * @param execOutput true to execute output query.
    */
   private void resetAssembly(Assembly assembly, ChangedAssemblyList clist,
                              boolean initing, boolean execOutput, boolean toggleMaxMode,
                              Map<AssemblyEntry, Set<AssemblyRef>> scriptDependencies)
   {
      AssemblyEntry entry = assembly.getAssemblyEntry();

      // execute onInit and onLoad of embedded sheet on initial load
      if(assembly instanceof Viewsheet) {
         try {
            VSAssemblyInfo info = (VSAssemblyInfo) assembly.getInfo();

            //  Execute the container's assembly scripts that modify the nested viewsheet's parameters
            //  so that those parameters can be used in the nested viewsheet's onInit script
            if(info.isScriptEnabled() && info.getScript() != null &&
               info.getScript().contains("thisParameter"))
            {
               executeView(entry.getName(), false, initing);
            }

            ViewsheetSandbox box = getSandbox(assembly.getAbsoluteName());

            try {
               box.processOnInit();
               box.processOnLoad(new ChangedAssemblyList(), true);

               // if the parent embedded viewsheet is also delayed, need to add its delay to the
               // child assemblies
               int nestedDelay = delayedVisibilityAssemblies.entrySet().stream()
                  .filter(e -> e.getValue().contains(assembly.getAbsoluteName()))
                  .map(Map.Entry::getKey)
                  .max(Integer::compare)
                  .orElse(0);

               if(!box.getDelayedVisibilityAssemblies().isEmpty()) {
                  for(Map.Entry<Integer, Set<String>> e : box.getDelayedVisibilityAssemblies().entrySet()) {
                     addDelayedVisibilityAssemblies(e.getKey() + nestedDelay, e.getValue());
                  }

               }
            }
            finally {
               box.clearDelayedVisibilityAssemblies();
            }
         }
         catch(Exception ex) {
            LOG.warn(
               "Failed to process onInit() and onLoad() scripts when resetting assembly: {}",
               entry, ex);
         }
      }

      try {
         inputDataChanged(
            entry, clist, false, initing, execOutput, toggleMaxMode, scriptDependencies);
      }
      catch(Exception ex) {
         if(!(ex instanceof ConfirmException)) {
            LOG.warn(
               "Failed to process input data changed event when resetting assembly: {}", entry, ex);
         }

         List<Exception> exs = WorksheetService.ASSET_EXCEPTIONS.get();

         if(ex instanceof ConfirmDataException && assembly != null) {
            ConfirmDataException cex = (ConfirmDataException) ex;
            cex.setName(assembly.getAbsoluteName());
         }

         if(exs != null) {
            exs.add(ex);
         }
      }

      if((assembly instanceof SelectionVSAssembly) ||
         (assembly instanceof InputVSAssembly) ||
         (assembly instanceof ChartVSAssembly))
      {
         try {
            outputDataChanged(
               entry, clist, false, initing, true, new HashMap<>(), scriptDependencies);
         }
         catch(Exception ex) {
            if(!(ex instanceof ConfirmException)) {
               LOG.warn(
                  "Failed to process output data changed event when resetting assembly: {}",
                  entry, ex);
            }

            List<Exception> exs = WorksheetService.ASSET_EXCEPTIONS.get();

            if(ex instanceof ConfirmDataException && assembly != null) {
               ConfirmDataException cex2 = (ConfirmDataException) ex;
               cex2.setName(assembly.getAbsoluteName());
            }

            if(exs != null) {
               exs.add(ex);
            }
         }
      }
   }

   /**
    * Get the viewsheet sandboxes.
    * @return the viewsheet sandboxes.
    */
   public ViewsheetSandbox[] getSandboxes() {
      return Stream.concat(bmap.values().stream(), Stream.of(this))
         .toArray(ViewsheetSandbox[]::new);
   }

   /**
    * Process the change according to hint, which is generated when modify an
    * assembly. The takes care of the propagation of changes on one assembly
    * to the other assemblies in the viewsheet or the base worksheet (embedded).
    *
    * @param name  the specified assembly name.
    * @param hint  the specified change hint.
    * @param clist the specified changed assembly list.
    */
   public void processChange(String name, int hint, ChangedAssemblyList clist) throws Exception {
      processChange(name, hint, clist, 0);
   }

   /**
    * Process the change according to hint, which is generated when modify an
    * assembly. The takes care of the propagation of changes on one assembly
    * to the other assemblies in the viewsheet or the base worksheet (embedded).
    *
    * @param name  the specified assembly name.
    * @param hint  the specified change hint.
    * @param clist the specified changed assembly list.
    * @param type result type defined in DataMap.
    */
   public void processChange(String name, int hint, ChangedAssemblyList clist, int type)
      throws Exception
   {
      int index = name.lastIndexOf('.');

      if(index >= 0) {
         ViewsheetSandbox box = getSandbox(name.substring(0, index));
         String embeddedName = name.substring(index + 1);
         box.processChange(embeddedName, hint, clist, type);

         if(clist.hasProcessedSelections()) {
            name = name.substring(0, index);
         }
      }

      // a newer change cancels the queries of the requests it supersedes. getData() runs a
      // query again if only such a cancel stopped it and the change didn't reset its assembly,
      // i.e. the change won't load it again (#78024)
      if((hint & VSAssembly.OUTPUT_DATA_CHANGED) == VSAssembly.OUTPUT_DATA_CHANGED) {
         cancel(false, true);
      }

      if((hint & VSAssembly.BINDING_CHANGED) != 0) {
         vs.fireEvent(Viewsheet.BINDING_CHANGED, name);
      }

      // the onLoad script reads the data of the tables, which must already be filtered by the
      // changed selection, otherwise it sees the previous selection's data (#79367)
      if(vs.getAssembly(name) instanceof SelectionVSAssembly) {
         applySelectionsToTables(Collections.singletonList((SelectionVSAssembly) vs.getAssembly(name)));
      }

      resetScriptable(type);
      processOnInit();
      processOnLoad(clist, true);

      // the script of a Date field may override the change made to it (Bug #85595)
      executeDateFieldScripts(Collections.singletonList(name));
      processChange0(name, hint, clist);
   }

   /**
    * Process the same change on several top-level assemblies of this viewsheet. The steps that
    * do not depend on the assembly (cancelling the queries it supersedes, resetting the scripts,
    * onInit and onLoad) run once, not once for each assembly.
    *
    * @param names the names of the assemblies, none of them in an embedded viewsheet.
    * @param hint  the specified change hint.
    * @param clist the specified changed assembly list.
    */
   public void processChange(Collection<String> names, int hint, ChangedAssemblyList clist)
      throws Exception
   {
      if((hint & VSAssembly.OUTPUT_DATA_CHANGED) == VSAssembly.OUTPUT_DATA_CHANGED) {
         cancel(false, true);
      }

      if((hint & VSAssembly.BINDING_CHANGED) != 0) {
         for(String name : names) {
            vs.fireEvent(Viewsheet.BINDING_CHANGED, name);
         }
      }

      // the onLoad script must see the tables filtered by any changed selection (#79367)
      List<SelectionVSAssembly> selections = new ArrayList<>();

      for(String name : names) {
         if(vs.getAssembly(name) instanceof SelectionVSAssembly) {
            selections.add((SelectionVSAssembly) vs.getAssembly(name));
         }
      }

      if(!selections.isEmpty()) {
         applySelectionsToTables(selections);
      }

      resetScriptable(0);
      processOnInit();
      processOnLoad(clist, true);

      executeDateFieldScripts(names);

      for(String name : names) {
         processChange0(name, hint, clist);
      }
   }

   /**
    * Apply the selections to the tables depending on them, and drop the cached data of the
    * assemblies on those tables so it is queried again under the new conditions. The onLoad
    * script reads such data, so this is only done if there is an onLoad script to run.
    * Dispatching and the processed state of the assemblies are left to processSelections().
    */
   private void applySelectionsToTables(Collection<SelectionVSAssembly> selections)
      throws Exception
   {
      if(hasOnLoadScript()) {
         applySelectionsToTables0(selections);
      }
   }

   /**
    * Apply the selections to the tables depending on them.
    * @return the names of those tables.
    */
   private Set<String> applySelectionsToTables0(Collection<SelectionVSAssembly> selections)
      throws Exception
   {
      Set<String> tables = new HashSet<>();

      for(SelectionVSAssembly selection : selections) {
         tables.addAll(getDependentTableNames(selection));
      }

      applySelectionConditions(tables);
      resetTableData(tables);
      return tables;
   }

   /**
    * Drop the cached data of the assemblies bound to the tables.
    */
   private void resetTableData(Set<String> tables) {
      for(Assembly vassembly : vs.getAssemblies()) {
         if(vassembly instanceof VSAssembly &&
            tables.contains(((VSAssembly) vassembly).getTableName()))
         {
            resetDataMap(vassembly.getName());
            clearScriptableCache(vassembly.getName());
         }
      }
   }

   private boolean hasOnLoadScript() {
      String onload = vs.getViewsheetInfo().getOnLoad();
      return vs.getViewsheetInfo().isScriptEnabled() && onload != null &&
         !onload.trim().isEmpty();
   }

   /**
    * Reset scope.
    * This causes the scope and initScope to be recreated as well as forces
    * the onInit script to re-executed.  It should be called whenever assemblies
    * are added/removed/modified such that the scope of the assembly scriptables
    * could be affected including the viewsheet scriptable.
    */
   private void resetScope() {
      scope = null;
      initScope = null;
      lastOnInit = "";
      processOnInit();
   }

   /**
    * Reset scriptable.
    */
   public void resetScriptable() {
      resetScriptable(ALL);
   }

   /**
    * Reset scriptable.
    * @param type result type defined in DataMap.
    */
   public void resetScriptable(int type) {
      Assembly[] arr = vs == null ? null : vs.getAssemblies();

      if(arr != null) {
         for(Assembly assembly : arr) {
            VSAScriptable scriptable = getScope().getVSAScriptable(assembly.getName());

            if(scriptable != null) {
               scriptable.clearCache(type);
            }
         }
      }
   }

   /**
    * Clear the script caches of an assembly, the table array and the data array of a table.
    */
   private void clearScriptableCache(String name) {
      VSAScriptable scriptable = getScope().getVSAScriptable(name);

      if(scriptable != null) {
         scriptable.clearCache(ALL);
      }

      if(scriptable instanceof TableDataVSAScriptable) {
         ((TableDataVSAScriptable) scriptable).clearDataArray();
      }
   }

   private void clearScriptableDataArrays() {
      Assembly[] arr = vs == null ? null : vs.getAssemblies();

      if(arr != null) {
         for(Assembly assembly : arr) {
            VSAScriptable scriptable = getScope().getVSAScriptable(assembly.getName());

            if(scriptable instanceof TableDataVSAScriptable) {
               ((TableDataVSAScriptable) scriptable).clearDataArray();
            }
         }
      }
   }

   /**
    * Process the change according to hint, which is generated when modify an
    * assembly. The takes care of the proporgation of changes on one assembly
    * to the other assemblies in the viewsheet or the base worksheet (embedded).
    */
   private void processChange0(String name, int hint, ChangedAssemblyList clist)
      throws Exception
   {
      Assembly assembly = vs.getAssembly(name);

      if(assembly == null) {
         return;
      }

      AssemblyEntry entry = assembly.getAssemblyEntry();

      try {
         if(assembly instanceof SelectionVSAssembly) {
            schanged.set(Boolean.TRUE);
         }

         if((hint & VSAssembly.INPUT_DATA_CHANGED) != 0) {
            inputDataChanged(entry, clist, true, false, true);
         }

         if((hint & VSAssembly.OUTPUT_DATA_CHANGED) != 0) {
            outputDataChanged(entry, clist, true, false);
         }

         if((hint & VSAssembly.VIEW_CHANGED) != 0) {
            viewChanged(entry, clist, true, false, true);
         }

         if((hint & VSAssembly.DETAIL_INPUT_DATA_CHANGED) != 0) {
            detailInputDataChanged(entry, clist);
         }

         processScriptAssociation(entry, clist, vs.getScriptDependings());
         processSelections(entry, clist, true, false, new HashSet<>());
      }
      catch(DependencyCycleException ex) {
         List<Exception> exs = WorksheetService.ASSET_EXCEPTIONS.get();

         if(exs != null) {
            exs.add(ex);
         }
      }
      finally {
         schanged.set(null);
      }

      // processSelections() above may have changed conditions so cached data in dmap
      // should not be reused when output assemblies are subsequently executed.
      // mirrors the same clearing done in the reset() path (see reset()).
      for(AssemblyEntry dataEntry : clist.getDataList()) {
         resetDataMap(dataEntry.getName());
      }
   }

   /**
    * Process the script association.
    * @param entry the specified assembly entry.
    * @param clist the specified changed assembly list.
    */
   private void processScriptAssociation(AssemblyEntry entry, ChangedAssemblyList clist,
                                         Map<AssemblyEntry, Set<AssemblyRef>> scriptDependencies)
   {
      if(entry == null || clist.isScriptDone(entry)) {
         return;
      }

      clist.addScriptDone(entry);
      Assembly assembly = vs.getAssembly(entry);

      if(!clist.getSelectionList().contains(entry) && (assembly instanceof SelectionVSAssembly)) {
         clist.getSelectionList().add(entry);
      }

      addAssemblyEntries(entry, clist);
      List<AssemblyEntry> entryList = new ArrayList<>();
      List<String> processed = new ArrayList<>();
      processScriptAssociation0(clist, entryList, processed, scriptDependencies);
   }

   /**
    * Process the script association.
    * @param clist the specified changed assembly list.
    */
   private void processScriptAssociation0(ChangedAssemblyList clist, List<AssemblyEntry> entryList,
                                          List<String> processed,
                                          Map<AssemblyEntry, Set<AssemblyRef>> scriptDependencies)
   {
      boolean changed = copyChangedEntries(clist.getDataList(), entryList) ||
                        copyChangedEntries(clist.getViewList(), entryList);

      for(AssemblyEntry entry : entryList) {
         if(processed.contains(entry.getAbsoluteName())) {
            continue;
         }

         processed.add(entry.getAbsoluteName());
         Set<AssemblyRef> refs = scriptDependencies.get(entry);

         if(refs != null) {
            for(AssemblyRef ref : refs) {
               addAssemblyEntries(ref.getEntry(), clist);
            }
         }
      }

      if(changed) {
         processScriptAssociation0(clist, entryList, processed, scriptDependencies);
      }
   }

   /**
    * Copy the changed assembly entries.
    */
   private boolean copyChangedEntries(List changedList,
                                      List<AssemblyEntry> entryList)
   {
      if(changedList == null) {
         return false;
      }

      boolean changed = false;
      Iterator iterator = changedList.iterator();

      while(iterator.hasNext()) {
         AssemblyEntry entry = (AssemblyEntry) iterator.next();

         if(entryList.contains(entry)) {
            continue;
         }

         changed = true;
         entryList.add(entry);
      }

      return changed;
   }

   /**
    * Add the assembly entry in changed assembly list.
    */
   private void addAssemblyEntries(AssemblyEntry entry, ChangedAssemblyList clist) {
      if(!clist.getDataList().contains(entry)) {
         clist.getDataList().add(entry);
      }

      if(!clist.getViewList().contains(entry)) {
         clist.getViewList().add(entry);
      }

      vset.remove(entry.getName());

      if(vs.getAssembly(entry) instanceof TableVSAssembly ||
         vs.getAssembly(entry) instanceof CrosstabVSAssembly)
      {
         dmap.remove(entry.getName(), DataMap.VSTABLE);
      }
   }

   /**
    * Check if is selection changed.
    */
   private boolean isSelectionChanged() {
      Object obj = schanged.get();
      return Boolean.TRUE.equals(obj);
   }

   /**
    * Process onInit javascript attached to this viewsheet.
    */
   public void processOnInit() {
      String onInit = vs.getViewsheetInfo().getOnInit();

      // execute for first time or whenever onInit is changed
      if(vs.getViewsheetInfo().isScriptEnabled() && !Tool.equals(onInit, lastOnInit)) {
         Principal oPrincipal = ThreadContext.getContextPrincipal();
         String vsOrgID = vs.getEntry() != null ? vs.getEntry().getOrgID():
                          vs.getRuntimeEntry() != null ? vs.getRuntimeEntry().getOrgID() : null;

         if(SUtil.isDefaultVSGloballyVisible(user) &&
               !Tool.equals(vsOrgID, OrganizationManager.getInstance().getCurrentOrgID()) &&
               Tool.equals(Organization.getDefaultOrganizationID(), vsOrgID)) {
            IdentityID pId = IdentityID.getIdentityIDFromKey(oPrincipal.getName());
            pId.setOrgID(Organization.getDefaultOrganizationID());
            XPrincipal tmpPrincipal = new XPrincipal(pId);
            tmpPrincipal.setOrgId(Organization.getDefaultOrganizationID());
            ThreadContext.setContextPrincipal(tmpPrincipal);
         }

         try {
            executeVSScript(lastOnInit = onInit, null, TitleWriter.Kind.ON_INIT, null);

            boolean scriptSelected = Arrays.stream(vs.getAssemblies())
               .filter(a -> a instanceof AbstractSelectionVSAssembly)
               .anyMatch(a -> ((AbstractSelectionVSAssembly) a).getScriptSelectedValues() != null);

            // if script set selection list states, we should run the associations so it behaves
            // like as if a user has clicked on it. (45130)
            if(scriptSelected) {
               reset(new ChangedAssemblyList());
            }

            final ViewsheetScope scope = this.scope;

            // save the initScope and use it on reset to avoid variables
            // set in init scope being lost on reset
            if(scope != null) {
               ViewsheetScope initScope = (ViewsheetScope) scope.clone();
               this.initScope = initScope;
               // add the initScope to the env, so if the env has not be init'ed,
               // it would be init'ed property with the parent scope set to
               // the script engine
               scope.getScriptEnv().put("__initViewsheetScope", initScope);
            }
         }
         finally {
            if(!Tool.equals(ThreadContext.getContextPrincipal(), oPrincipal)) {
               ThreadContext.setContextPrincipal(oPrincipal);
            }
         }
      }
      else if(!vs.getViewsheetInfo().isScriptEnabled() || Tool.isEmptyString(onInit)) {
         dropTitleWrites(() -> beginTitleScript(TitleWriter.Kind.ON_INIT));
      }
   }

   /**
    * Update onInit script without executing the script
    */
   public void updateLastOnInit() {
      String onInit = vs.getViewsheetInfo().getOnInit();
      lastOnInit = onInit;
   }

   /**
    * After changing for Bug #45263, each thread can only used the variable execute result of itself, so need
    * process onload script for export thread.
    *
    * <p>The onLoad scripts of the embedded viewsheets (at any depth) are re-run here as well, after
    * this sheet's own, parent before child, so a failure of any of them is recorded in this box's
    * {@link #getExportScriptError()}, the only flag the exporters read. Their open-time runs (host
    * reset) swallow script errors, and remembering those would report a failure of another request
    * (the current-view export reuses the live viewer box). Like the existing re-run of this sheet's
    * own onLoad, re-running an embedded onLoad changes the live embedded box's variables. (#78255)
    *
    * <p>A script error is recorded and the export goes on with a warning (#76780), except a load
    * failure: an onLoad script that read a table which failed to load in a scheduled run (a
    * {@link TableLoadException} in the cause chain) fails the export with it, after every onLoad
    * has run, as a failed exported table does. Only a reader that must fail (a scheduled run) ever
    * gets one. (#78445)
    *
    * @throws TableLoadException if an onLoad script, this sheet's or an embedded one's, failed on
    *                            a table that failed to load.
    */
   public void prepareForExport() {
      exportScriptError = null;
      exportLoadFailure = null;
      synchronized(exportFailedAssemblies) {
         exportFailedAssemblies.clear();
      }

      try {
         // executeVSScript() (invoked by processOnLoad() to actually run the onLoad
         // script) catches and swallows the script's own exception so it never
         // propagates here (#77183) -- pass a handler so that specific failure is
         // still captured and logged at ERROR, without changing behavior for any
         // other processOnLoad() caller or for the onInit script, which also runs
         // through executeVSScript().
         processOnLoad(new ChangedAssemblyList(), false, this::recordExportScriptError);
      }
      catch(Exception ex) {
         // An onLoad script routinely sets the query parameters the whole sheet is
         // filtered by, so swallowing this quietly is not a cosmetic loss: every
         // query then runs unfiltered and the export is a structurally valid file
         // of the wrong data, sized to whatever the unfiltered result turned out to
         // be. Nothing downstream can tell it apart from a good export. Record it
         // so the exporter can say so on the document. (#76780)
         recordExportScriptError(ex);
      }

      prepareEmbeddedForExport(vs);

      // thrown only here, after every onLoad ran, so the box is left as by a recorded error
      if(exportLoadFailure != null) {
         throw new TableLoadException(exportLoadFailure);
      }
   }

   /**
    * Re-run the onLoad script of each embedded viewsheet of the specified sheet, then of the
    * viewsheets embedded in it, recording a failure into this box's export flag. All embedded
    * sandboxes live in the root's {@code bmap}, keyed by absolute name; the walk follows the
    * assembly tree so a parent always runs before its children and sees the variables it sets.
    * Only existing sandboxes are run: one that was never created never ran its onLoad. (#78255)
    */
   private void prepareEmbeddedForExport(Viewsheet sheet) {
      if(sheet == null) {
         return;
      }

      for(Assembly assembly : sheet.getAssemblies()) {
         if(!(assembly instanceof Viewsheet embedded)) {
            continue;
         }

         String name = embedded.getAbsoluteName();
         ViewsheetSandbox box = root.bmap.get(name);

         if(box != null) {
            Consumer<Exception> handler = ex -> recordExportScriptError(ex, name);

            try {
               box.processOnLoad(new ChangedAssemblyList(), false, handler);
            }
            catch(Exception ex) {
               handler.accept(ex);
            }
         }

         prepareEmbeddedForExport(embedded);
      }
   }

   private void recordExportScriptError(Exception ex) {
      recordExportScriptError(ex, getSheetName());
   }

   /**
    * Start an export on the current thread in which a component script that fails is skipped
    * instead of failing the export, like the viewer's refresh does ({@code executeView}). The
    * failure is logged and recorded for {@link #getExportSkippedScript()}, so the exporter can
    * say so on the document. Every script run through {@link #executeScript(VSAssembly, boolean)}
    * on this thread while the returned scope is open is covered, including the re-runs of a
    * table's, time slider's or selection's script from its data read. Other threads, and the
    * viewer, are not affected. Scopes nest.
    */
   public static ExportScriptSkip skipScriptErrorsForExport() {
      exportScriptSkipDepth.set(exportScriptSkipDepth.get() + 1);
      return new ExportScriptSkip();
   }

   /**
    * Scope of {@link #skipScriptErrorsForExport()}; close it when the export ends.
    */
   public static final class ExportScriptSkip implements AutoCloseable {
      private boolean closed;

      @Override
      public void close() {
         if(!closed) {
            closed = true;
            int depth = exportScriptSkipDepth.get() - 1;

            if(depth <= 0) {
               exportScriptSkipDepth.remove();
            }
            else {
               exportScriptSkipDepth.set(depth);
            }
         }
      }
   }

   /**
    * Skip a component script failure if this thread is exporting. A stop (timeout or cancel)
    * and a failed table load are never skipped: they fail the export, as everywhere else an
    * ordinary script error is tolerated. (#81796)
    *
    * @return true if the failure was skipped, false if the caller must rethrow it.
    */
   private boolean skipExportScriptError(VSAssembly assembly, ScriptException ex) {
      boolean skipped = skipExportScriptError(assembly.getAbsoluteName(), ex);

      // inside an export of this sandbox, also name the assembly on the document and don't run
      // its script again when its data is read (#76765)
      if(skipped && exportDepth.get() > 0) {
         synchronized(exportFailedAssemblies) {
            exportFailedAssemblies.add(assembly.getAbsoluteName());
         }
      }

      return skipped;
   }

   /**
    * Skip the failure of a dynamic property expression ("=expression") of an assembly if this
    * thread is exporting, and record it like a failed component script so the exporter says so
    * on the document. The viewer's refresh leaves such a property unset and goes on, and so
    * does the export. A stop and a failed table load are never skipped. (#82120)
    *
    * @param assemblyName the name of the assembly whose property failed.
    * @return true if the failure was skipped, false if the caller must handle it.
    */
   public boolean skipExportDynamicValueError(String assemblyName, ScriptException ex) {
      return skipExportScriptError(assemblyName, ex);
   }

   private boolean skipExportScriptError(String assemblyName, ScriptException ex) {
      if(exportScriptSkipDepth.get() <= 0) {
         return false;
      }

      ScriptTimeoutGuard.rethrowStop(ex);
      TableLoadException.rethrow(ex);

      if(root.exportSkippedScript == null) {
         root.exportSkippedScript = ex;
      }

      Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
      LOG.warn("Skipped the failing script of \"{}\" in the export of \"{}\": {}",
               assemblyName, getSheetName(), cause.getMessage());
      LOG.debug("Script failure skipped in export", ex);
      return true;
   }

   /**
    * The first component script failure that an export skipped, or {@code null} if none was.
    * Unlike {@link #getExportScriptError()} it is not reset by {@link #prepareForExport()}
    * (a preview export runs scripts before that), but by {@link #clearExportSkippedScript()}.
    */
   public Exception getExportSkippedScript() {
      return root.exportSkippedScript;
   }

   /**
    * Forget the skipped script failure, when the export that skipped it has ended.
    */
   public void clearExportSkippedScript() {
      root.exportSkippedScript = null;
   }

   /**
    * Records this export's script error (first one wins, so a later, unrelated
    * failure can't overwrite it) and logs it at ERROR -- the export is wrong, not
    * merely suspect. Called both when the onLoad script's own exception is
    * captured via {@link #executeVSScript} (through {@link #processOnLoad}'s
    * handler) and when some other exception escapes {@link #processOnLoad} back
    * up to {@link #prepareForExport}'s own catch.
    * @param sheetName the name of the sheet whose onLoad failed, this sheet or an embedded one.
    */
   private void recordExportScriptError(Exception ex, String sheetName) {
      if(exportScriptError == null) {
         exportScriptError = ex;
      }

      // kept apart from the first error, so an earlier plain error can't hide it (#78445)
      if(exportLoadFailure == null) {
         exportLoadFailure = TableLoadException.find(ex);
      }

      LOG.error("Failed to process the onLoad script for export of \"{}\"; the exported " +
                   "content will not reflect anything that script sets, including any " +
                   "query parameters it computes", sheetName, ex);
   }

   /**
    * The exception from the onLoad script run by {@link #prepareForExport()}, or
    * {@code null} if it succeeded or has not run. Read by the exporters so a
    * failed sheet script is visible on the exported document rather than only in
    * the server log.
    */
   public Exception getExportScriptError() {
      return exportScriptError;
   }

   /**
    * Run an assembly's script for an export. A script that throws must not fail the whole
    * export: the failure is recorded, see {@link #getExportFailedAssemblies()}, the assembly
    * is exported as its binding renders without the script's effect, and every other assembly
    * is still exported. A script that was stopped (timeout or cancel) and the lock stall, lost
    * swap file and load failures still propagate. (#76765)
    * @param assembly the assembly whose script is run.
    * @return changing hint of assembly info.
    */
   public int executeScriptForExport(VSAssembly assembly) throws Exception {
      // the viewer and the composer keep failing on a script error
      if(exportDepth.get() == 0) {
         return executeScript(assembly);
      }

      try {
         return executeScript(assembly);
      }
      catch(ScriptException ex) {
         if(ScriptTimeoutGuard.isStop(ex) || LockStallException.find(ex) != null ||
            SwapFileReadException.find(ex) != null || DataUnavailable.find(ex) != null ||
            TableLoadException.find(ex) != null)
         {
            throw ex;
         }

         String name = assembly.getAbsoluteName();
         synchronized(exportFailedAssemblies) {
            exportFailedAssemblies.add(name);
         }

         LOG.error("Failed to execute the script of assembly \"{}\" for export; it is " +
                      "exported without the effect of its script", name, ex);
         return VSAssembly.NONE_CHANGED;
      }
   }

   /**
    * The assemblies whose script failed in the current export, in the order they failed, or an
    * empty list. Read by the exporters so the failure is visible on the exported document.
    */
   public List<String> getExportFailedAssemblies() {
      synchronized(exportFailedAssemblies) {
         return new ArrayList<>(exportFailedAssemblies);
      }
   }

   /**
    * Start an export on this sandbox. A counter, not a flag, so an export that ends does not end
    * the state of another one still running on the sandbox. Pair with {@link #endExport()}.
    */
   public void beginExport() {
      exportDepth.incrementAndGet();
   }

   /**
    * End an export: once the last export on this sandbox ends, the assemblies whose script
    * failed are not remembered, so the viewer and the next export run those scripts again.
    */
   public void endExport() {
      if(exportDepth.decrementAndGet() > 0) {
         return;
      }

      exportDepth.set(0);

      synchronized(exportFailedAssemblies) {
         exportFailedAssemblies.clear();
      }

      setExportFormat(null);
   }

   private boolean isExportScriptFailed(String name) {
      synchronized(exportFailedAssemblies) {
         return exportFailedAssemblies.contains(name);
      }
   }

   /**
    * Process onLoad script if onLoad has not been executed.
    */
   public void processOnLoadIf() throws Exception {
      if(!onLoadExeced) {
         processOnLoad(new ChangedAssemblyList(), false);
      }
   }

   private void processOnLoad(ChangedAssemblyList clist, boolean processDependency)
         throws Exception
   {
      processOnLoad(clist, processDependency, null);
   }

   /**
    * Push the variables an onLoad script added, changed or removed into the existing embedded
    * viewsheet sandboxes. An embedded sandbox copies the root variable table once, when it is
    * created, which for a direct child is before the root onLoad runs. A variable is only
    * updated if the embedded sandbox still holds the value it inherited, so a value the
    * embedded viewsheet wrote itself (onInit, input assembly) is kept.
    * @param ovars the root variables before the onLoad script.
    * @param vars the root variables after the onLoad script.
    */
   private void pushVariablesToEmbedded(VariableTable ovars, VariableTable vars) {
      if(bmap.isEmpty()) {
         return;
      }

      Set<String> keys = new HashSet<>();
      Enumeration<String> iter = ovars.keys();

      while(iter.hasMoreElements()) {
         keys.add(iter.nextElement());
      }

      iter = vars.keys();

      while(iter.hasMoreElements()) {
         keys.add(iter.nextElement());
      }

      for(String key : keys) {
         boolean added = vars.contains(key);
         Object nval;

         try {
            Object oval = ovars.get(key);
            nval = vars.get(key);

            if(ovars.contains(key) == added && Tool.equals(oval, nval)) {
               continue;
            }
         }
         catch(Exception ex) {
            LOG.debug("Failed to read variable: {}", key, ex);
            continue;
         }

         for(ViewsheetSandbox box : bmap.values()) {
            VariableTable vtable = box.getVariableTable();

            if(vtable == null) {
               continue;
            }

            try {
               // a refresh and an export may push at the same time, and neither may see the value
               // of the other without its record
               synchronized(box.inheritedVars) {
                  boolean has = box.inheritedVars.containsKey(key) || vtable.contains(key);
                  Object inherited = box.inheritedVars.get(key);

                  // the embedded viewsheet changed the value itself
                  if(has && !Tool.equals(inherited, vtable.get(key))) {
                     continue;
                  }

                  if(added) {
                     vtable.put(key, nval);
                     box.inheritedVars.put(key, nval);
                  }
                  else {
                     vtable.remove(key);
                     box.inheritedVars.remove(key);
                  }
               }
            }
            catch(Exception ex) {
               LOG.debug("Failed to update variable {} of embedded viewsheet", key, ex);
            }
         }
      }
   }

   /**
    * Drop the data of this sandbox, and of those embedded in it, after an export view of it changed
    * the variables they share. The next onLoad here finds the variables as they should be, so it
    * would keep the data queried with the old ones. The read times stay, as after any reset.
    */
   private void dropDataOfOldVariables() {
      if(disposed) {
         return;
      }

      metarep.clear();

      for(Assembly assembly : vs.getAssemblies()) {
         String name = assembly.getName();

         if(assembly instanceof Viewsheet) {
            ViewsheetSandbox box = root.bmap.get(assembly.getAbsoluteName());

            if(box != null) {
               box.dropDataOfOldVariables();
            }

            continue;
         }

         // first, so that a query that is running isn't cached
         tmap.put(name, System.currentTimeMillis());
         dmap.removeAll(name);
         dKeyMap.removeAll(name);
         clearGraph(name);
         syncFormData(name);
      }
   }

   /**
    * Process onLoad javascript attached to this viewsheet.
    * @param processDependency true to check if assemblies may have been
    * changed and trigger cascading selection processing
    * @param onLoadScriptError if non-null, invoked with the onLoad script's own
    * exception when {@link #executeVSScript} catches and swallows it, so a caller
    * (only {@link #prepareForExport}) can observe that specific failure. This does
    * not change behavior for any other caller of this method.
    */
   private void processOnLoad(ChangedAssemblyList clist, boolean processDependency,
                               Consumer<Exception> onLoadScriptError)
         throws Exception
   {
      String onload = vs.getViewsheetInfo().getOnLoad();
      onLoadExeced = true;

      if(!hasOnLoadScript()) {
         dropTitleWrites(() -> beginTitleScript(TitleWriter.Kind.ON_LOAD));
         return;
      }

      Set<AssemblyRef> refs = new HashSet<>();

      if(processDependency) {
         VSUtil.getReferencedAssets(onload, refs, vs, null);
      }

      Iterator<AssemblyRef> iterator = refs.iterator();
      List<VSAssembly> assemblies = new ArrayList<>();

      while(iterator.hasNext()) {
         AssemblyRef ref = iterator.next();
         String name = ref.getEntry().getName();
         boolean contained = vs.containsAssembly(name);

         if(contained) {
            VSAssembly assembly = vs.getAssembly(name);
            assemblies.add(assembly);
         }
      }

      int size = assemblies.size();

      if(size > 0) {
         // sort these might-be-changed viewsheet assemblies to make sure that
         // the root ones can process changes first
         Tool.mergeSort(assemblies, new DependencyComparator(vs, true));

         for(int i = 0; i < size; i++) {
            VSAssembly assembly = assemblies.get(i);
            assemblies.set(i, (VSAssembly) assembly.clone());
         }
      }

      VariableTable vars = getVariableTable();
      VariableTable ovars = vars.clone();

      executeVSScript(onload, ViewsheetScope.VIEWSHEET_SCRIPTABLE, TitleWriter.Kind.ON_LOAD,
                      onLoadScriptError);

      // variable changed, clear cached data
      if(!vars.equals(ovars)) {
         metarep.clear();
         pushVariablesToEmbedded(ovars, vars);

         if(exportSource != null) {
            exportSource.dropDataOfOldVariables();
         }

         reset(clist);
      }

      // after executing script, it's time to process change one by one
      for(int i = 0; i < size; i++) {
         VSAssembly assembly = assemblies.get(i);
         String name = assembly.getName();
         VSAssembly assembly2 = vs.getAssembly(name);
         int hint = assembly.setVSAssemblyInfo(
            ((VSAssembly) assembly2.clone()).getVSAssemblyInfo());

         if(assembly instanceof SelectionListVSAssembly) {
            SelectionListVSAssembly sassembly = (SelectionListVSAssembly) assembly;
            SelectionListVSAssembly sassembly2 = (SelectionListVSAssembly) assembly2.clone();
            hint = hint | sassembly.copyStateSelection(sassembly2);
         }

         if(hint != 0) {
            processChange0(name, hint, clist);
         }
      }
   }

   /**
    * Execute viewsheet scope script.
    * @param kind which script it is.
    * @param scriptError if non-null, invoked with the script's own exception when it
    * is caught here and would otherwise only be logged/swallowed. See
    * {@link #processOnLoad(ChangedAssemblyList, boolean, Consumer)}.
    */
   private void executeVSScript(String cmd, String scriptable, TitleWriter.Kind kind,
                                Consumer<Exception> scriptError)
   {
      if(cmd == null || cmd.trim().length() == 0) {
         dropTitleWrites(() -> beginTitleScript(kind));
         return;
      }

      TitleScript titleScript = beginTitleScript(kind);

      try {
         ProfileUtils.addExecutionBreakDownRecord(getTopBoxID(),
            ExecutionBreakDownRecord.JAVASCRIPT_PROCESSING_CYCLE, args -> {
               getScope().execute(cmd, scriptable);
         });

         //getScope().execute(cmd, scriptable);
      }
      catch(Exception ex) {
         if(LOG.isDebugEnabled()) {
            LOG.debug("Failed to execute viewsheet script", ex);
         }
         else {
            LOG.warn("Failed to execute viewsheet script: {}", ex.getMessage());
         }

         if(scriptError != null) {
            scriptError.accept(ex);
         }

         CoreTool.addUserMessage(ex.getMessage());
      }
      finally {
         endTitleScript(titleScript);
      }
   }

   /**
    * Process the detail input data changed event.
    * @param entry the specified assembly entry.
    * @param clist the changed assembly list.
    */
   private void detailInputDataChanged(AssemblyEntry entry, ChangedAssemblyList clist) {
      if(disposed) {
         return;
      }

      if(!(vs.getAssembly(entry) instanceof DataVSAssembly)) {
         return;
      }

      DataVSAssembly assembly = (DataVSAssembly) vs.getAssembly(entry);
      String dtname = assembly.getName();
      AssemblyEntry tentry = new AssemblyEntry(dtname, Viewsheet.TABLE_VIEW_ASSET);

      if(!clist.getDataList().contains(tentry)) {
         clist.getDataList().add(tentry);
      }

      for(int type : dmap.getTypes(dtname)) {
         if((type & DataMap.DETAIL) == DataMap.DETAIL) {
            dmap.remove(dtname, type);
         }
      }
   }

   /**
    * Process the input data changed event.
    * @param entry the specified assembly entry.
    * @param clist the changed assembly list.
    * @param rselection <tt>true</tt> to reset selection, <tt>false</tt>
    * otherwise.
    * @param initing <tt>true</tt> if initing the viewsheet.
    * @param execOutput true to execute output query.
    */
   private void inputDataChanged(AssemblyEntry entry, ChangedAssemblyList clist,
                                 boolean rselection, boolean initing,
                                 boolean execOutput) throws Exception
   {
      inputDataChanged(
         entry, clist, rselection, initing, execOutput, false, vs.getScriptDependings());
   }

   /**
    * Process the input data changed event.
    * @param entry the specified assembly entry.
    * @param clist the changed assembly list.
    * @param rselection <tt>true</tt> to reset selection, <tt>false</tt>
    * otherwise.
    * @param initing <tt>true</tt> if initing the viewsheet.
    * @param execOutput true to execute output query.
    * @param toggleMaxMode the toggle max/normal mode status.
    */
   private void inputDataChanged(AssemblyEntry entry, ChangedAssemblyList clist,
                                 boolean rselection, boolean initing,
                                 boolean execOutput, boolean toggleMaxMode,
                                 Map<AssemblyEntry, Set<AssemblyRef>> scriptDependencies)
      throws Exception
   {
      inputDataChanged(
         entry, clist, rselection, initing, execOutput, toggleMaxMode, new HashMap<>(),
         scriptDependencies);
   }

   /**
    * Process the input data changed event.
    * @param entry the specified assembly entry.
    * @param clist the changed assembly list.
    * @param rselection <tt>true</tt> to reset selection, <tt>false</tt>
    * otherwise.
    * @param initing <tt>true</tt> if initing the viewsheet.
    * @param execOutput true to execute output query.
    * @param toggleMaxMode the toggle max/normal mode status.
    */
   private void inputDataChanged(AssemblyEntry entry, ChangedAssemblyList clist,
                                 boolean rselection, boolean initing,
                                 boolean execOutput, boolean toggleMaxMode,
                                 Map<AssemblyEntry, Boolean> inputChangeMap,
                                 Map<AssemblyEntry, Set<AssemblyRef>> scriptDependencies)
      throws Exception
   {
      // assembly name not unique across sub-sheets. (59099)
      AssemblyEntry fullEntry = new AssemblyEntry(
         this.entry.getPath() + "/" + entry.getAbsoluteName(), entry.getType());

      if(disposed || ignoreChange(entry) ||
         clist != null && clist.isInputChangeProcessed(fullEntry))
      {
         return;
      }

      Assembly vsAssembly = entry.isVSAssembly() ? vs.getAssembly(entry) : null;

      if(!(vsAssembly instanceof OutputVSAssembly) || execOutput) {
         clist.addInputChangeProcessed(fullEntry);
      }

      if(inputChangeMap == null) {
         inputChangeMap = new HashMap<>();
      }

      if(entry.isVSAssembly()) {
         if(inputChangeMap.get(entry) != null &&  inputChangeMap.get(entry)) {
            String message = Catalog.getCatalog()
               .getString("viewer.assembly.cycleDependOnWarning",
               entry.getAbsoluteName());
            throw new DependencyCycleException(message);
         }

         inputChangeMap = Tool.deepCloneMap(inputChangeMap);
         inputChangeMap.put(entry, true);
      }

      String vname = null;

      if(vs != null) {
         vname = vs.getName();
      }

      String name = entry.getName();
      boolean ready = clist.getReadyList().contains(entry) ||
         clist.getProcessedList().contains(entry);
      processScriptAssociation(entry, clist, scriptDependencies);

      // worksheet assembly?
      if(entry.isWSAssembly()) {
         if(wbox != null) {
            wbox.resetTableLens(name);

            // only reset metadata if it's not directply caused by a selection
            // change on the same table
            if(name.startsWith(VSAssembly.SELECTION)) {
               metarep.resetTableMetaData(name.substring(VSAssembly.SELECTION.length()));
            }

            Assembly[] arr = vs.getAssemblies();
            String aname = entry.getName();

            for(int i = 0; i < arr.length; i++) {
               if(!(arr[i].getInfo() instanceof BindableVSAssemblyInfo)) {
                  continue;
               }

               BindableVSAssemblyInfo info = (BindableVSAssemblyInfo) arr[i].getInfo();
               BindingInfo binfo = info.getBindingInfo();

               if(binfo == null || !Tool.equals(binfo.getTableName(), aname)) {
                  continue;
               }

               AssemblyEntry inputEntry = arr[i].getAssemblyEntry();
               AssemblyEntry inputFullEntry = new AssemblyEntry(
                  this.entry.getPath() + "/" + inputEntry.getAbsoluteName(), inputEntry.getType());

               if(clist.isInputChangeProcessed(inputFullEntry)) {
                  clist.removeInputChangeProcessed(inputFullEntry);
               }
            }
         }
      }
      // viewsheet assembly?
      else if(entry.isVSAssembly()) {
         if(!ready) {
            boolean schanged = isSelectionChanged();
            dmap.removeAll(name, !schanged);
            dKeyMap.removeAll(name, !schanged);
            clearGraph(name);
            tmap.put(name, System.currentTimeMillis());

            if(!toggleMaxMode && !isExportRefresh()) {
               syncFormData(name);
            }

            VSAssembly assembly = vs.getAssembly(name);

            // fix Bug #48737, should clear metadata if selection list/tree binded any calcfield.
            if((assembly instanceof SelectionListVSAssembly ||
               assembly instanceof SelectionTreeVSAssembly) &&
               ((SelectionVSAssemblyInfo) assembly.getVSAssemblyInfo()).bindedCalcFields())
            {
               String table =
                  ((SelectionVSAssemblyInfo) assembly.getVSAssemblyInfo()).getFirstTableName();
               metarep.resetTableMetaData(table);
            }
         }
      }
      else {
         throw new RuntimeException("Unsupported assembly found: "  + entry);
      }

      // viewsheet assembly?
      if(entry.isVSAssembly()) {
         if(!clist.getDataList().contains(entry)) {
            clist.getDataList().add(entry);
         }

         Assembly[] arr = vs.getAssemblies();
         String aname = entry.getName();

         for(int i = 0; i < arr.length; i++) {
            if(arr[i] instanceof TimeSliderVSAssembly) {
               TimeSliderVSAssembly slider = (TimeSliderVSAssembly) arr[i];

               if(slider.getSourceType() == XSourceInfo.VS_ASSEMBLY) {
                  String source = slider.getTableName();

                  if(aname.equals(source)) {
                     AssemblyEntry e = arr[i].getAssemblyEntry();

                     if(!clist.getDataList().contains(e)) {
                        clist.getDataList().add(e);
                        inputDataChanged(
                           e, clist, rselection, initing, execOutput, toggleMaxMode,
                           scriptDependencies);
                     }
                  }
               }
            }
            else if(arr[i] instanceof DataVSAssembly) {
               SourceInfo sourceInfo = ((DataVSAssembly) arr[i]).getSourceInfo();

               if(sourceInfo != null && sourceInfo.getType() == XSourceInfo.VS_ASSEMBLY) {
                  String source = VSUtil.getVSAssemblyBinding(sourceInfo.getSource());

                  if(aname.equals(source)) {
                     AssemblyEntry e = arr[i].getAssemblyEntry();

                     if(!clist.getDataList().contains(e)) {
                        clist.getDataList().add(e);
                        inputDataChanged(
                           e, clist, rselection, initing, execOutput, toggleMaxMode,
                           scriptDependencies);
                     }
                  }
               }
            }
         }
      }
      // worksheet assembly
      else if(!clist.getTableList().contains(entry)) {
         clist.getTableList().add(entry);
      }

      try {
         Assembly assembly = entry.isVSAssembly() ? vs.getAssembly(entry) : null;

         if(assembly instanceof OutputVSAssembly && execOutput) {
            executeOutput(entry);
         }
         else if(assembly instanceof ListInputVSAssembly) {
            Object data = getData(entry.getName());
            ListInputVSAssembly lassembly = (ListInputVSAssembly) assembly;

            if(data != null) {
               // Sort and format a copy the same way executeView() does, so that the
               // automatic value (first value) picked by validate() and written to the
               // variable table by refreshVariable() is the first displayed value, not
               // the first unsorted one. Inputs sharing a variable then start in sync
               // on that value (Bug #78081).
               ListData ldata = (ListData) ((ListData) data).clone();
               VSAQuery query = VSAQuery.createVSAQuery(this, lassembly, DataMap.NORMAL);
               ((InputVSAQuery) query).refreshView(ldata);
               lassembly.setLabels(ldata.getLabels());
               lassembly.setValues(ldata.getValues());
               lassembly.setFormats(ldata.getFormats());
            }
         }
      }
      catch(Exception ex) {
         boolean skipped = isCancelledCard(entry, ex);

         if(skipped) {
            LOG.debug("The query of the card {} was cancelled", entry.getName(), ex);
         }
         else if(!(ex instanceof ConfirmException || ex instanceof ScriptException)) {
            if(LOG.isDebugEnabled()) {
               LOG.warn("Failed to update input data for assembly: {}, {}", vname, entry.getName(), ex);
            }
            else {
               LOG.warn("Failed to update input data for assembly: {}, {} reason: {}",
                        vname, entry.getName(), ex.getMessage());
            }
         }

         List<Exception> exs = WorksheetService.ASSET_EXCEPTIONS.get();

         if(ex instanceof ConfirmDataException && entry != null) {
            ConfirmDataException cex = (ConfirmDataException) ex;
            cex.setName(entry.getAbsoluteName());
         }

         if(exs != null && !skipped) {
            exs.add(ex);
         }
      }

      AssemblyRef[] refs = vs.getDependings(entry);

      for(int i = 0; i < refs.length; i++) {
         if(ignoreChange(refs[i].getEntry())) {
            continue;
         }

         if(refs[i].getType() == AssemblyRef.INPUT_DATA &&
            !refs[i].getEntry().equals(entry))
         {
            inputDataChanged(refs[i].getEntry(), clist, rselection, initing,
                             execOutput, toggleMaxMode, inputChangeMap, scriptDependencies);
         }
         else if(refs[i].getType() == AssemblyRef.OUTPUT_DATA) {
            outputDataChanged(
               refs[i].getEntry(), clist, rselection, initing, true, inputChangeMap,
               scriptDependencies);
         }
         else if(refs[i].getType() == AssemblyRef.VIEW) {
            viewChanged(refs[i].getEntry(), clist, rselection, initing,
                        execOutput);
         }
      }

      // viewsheet assembly?
      if(entry.isVSAssembly()) {
         Assembly assembly = vs.getAssembly(entry);

         if(assembly instanceof SelectionVSAssembly) {
            SelectionVSAssembly sassembly = (SelectionVSAssembly) assembly;
            updateAssembly(sassembly, true);
            outputDataChanged(
               entry, clist, rselection, initing, true, inputChangeMap, scriptDependencies);
         }
         else if(assembly instanceof InputVSAssembly) {
            InputVSAssembly iassembly = (InputVSAssembly) assembly;
            new InputVSAQuery(this, iassembly.getAbsoluteName()).resetEmbeddedData(initing);
            updateAssembly(iassembly);
            outputDataChanged(
               entry, clist, rselection, initing, true, inputChangeMap, scriptDependencies);
         }
         else if(containsBrushSelection((VSAssembly) assembly)) {
            outputDataChanged(
               entry, clist, rselection, initing, false, inputChangeMap, scriptDependencies);
         }
      }
   }

   // check if it's doing a refresh for export.
   private static boolean isExportRefresh() {
      return ViewsheetSandbox.exportRefresh.get() != null && ViewsheetSandbox.exportRefresh.get();
   }

   /**
    * Execute output assembly query and set value and related options.
    */
   public void executeOutput(AssemblyEntry entry) throws Exception {
      Assembly assembly = vs.getAssembly(entry);

      if(!(assembly instanceof OutputVSAssembly)) {
         return;
      }

      // @by larryl, don't execute script here, otherwise the element
      // script will be executed before onLoad
      //executeScript((OutputVSAssembly) assembly);

      Object data = getData(entry.getAbsoluteName());
      OutputVSAssemblyInfo outputInfo = (OutputVSAssemblyInfo)
         assembly.getInfo();
      BindingInfo binding = outputInfo.getBindingInfo();
      boolean noBinding = binding == null || binding.isEmpty();
      boolean isText = assembly instanceof TextVSAssembly;
      boolean isImage = assembly instanceof ImageVSAssembly;

      // binding is not null, need to set data.
      if(data != null || !noBinding && (isText || outputNullToZero && !isImage)) {
         if(data == null) {
            boolean isDefaultText = assembly instanceof TextVSAssembly &&
               "text".equals(((TextVSAssembly) assembly).getTextValue());

            if(outputNullToZero && !isText) {
               data = 0;
            }
            // if result is null (e.g. aggregate on empty dataset), set the text to empty.
            // don't do this if the text has been changed so a placeholder text can be
            // specified for empty result
            else if(isDefaultText) {
               data = "";
            }
         }

         ((OutputVSAssembly) assembly).setValue(data);
      }
      else if(noBinding) {
         // @by stephenwebster, Originally for bug1407395559911, the output
         // assembly value is set to null here.  However, if the value is set
         // in the onInit script, the value is lost here.
         // For Bug #9617, Move the reset when the binding is modified to
         // EditPropertyOverEvent
         // ((OutputVSAssembly) assembly).setValue(null);
      }

      outputInfo.setOutputEnabled(data != null || !isRuntime() || noBinding ||
                                  outputInfo instanceof TextVSAssemblyInfo);

      if(outputInfo instanceof RangeOutputVSAssemblyInfo) {
         ((RangeOutputVSAssemblyInfo) outputInfo).setDefaultValues(true);
      }
   }

   /**
    * Check if ignore change.
    */
   private boolean ignoreChange(AssemblyEntry entry) {
      if(!isRuntime()) {
         return false;
      }

      return isForm(vs.getAssembly(entry));
   }

   /**
    * Check if form element.
    */
   private boolean isForm(Assembly assembly) {
      if(assembly instanceof ListInputVSAssembly) {
         ListInputVSAssemblyInfo info = (ListInputVSAssemblyInfo)
            assembly.getInfo();
         return info.isForm();
      }
      else if(assembly instanceof TextInputVSAssembly) {
         return true;
      }

      return false;
   }

   /**
    * Synchorize the form table data.
    */
   public void syncFormData(String name) {
      VSAScriptable scriptable = getScope().getVSAScriptable(name);

      if(scriptable instanceof TableDataVSAScriptable && !scriptChangedFormSet.contains(name)) {
         // a form table being built from the data before this reset must not be cached (#78398)
         fgens.merge(name, 1L, Long::sum);
         fmap.remove(name);
         scriptable.setAssembly(name);
      }
   }

   public void addScriptChangedForm(String name) {
      scriptChangedFormSet.add(name);
   }

   public void clearScriptChangedFormSet() {
      scriptChangedFormSet.clear();
   }

   /**
    * Get the standalone data assemblies.
    * @param vs the specified viewsheet.
    * @param table the specified table bound to by these data assemblies.
    */
   private Set<AssemblyEntry> getStandaloneDataAssemblies(Viewsheet vs, String table) {
      Set<AssemblyEntry> set = new HashSet<>();
      Assembly[] arr = vs.getAssemblies();

      for(int i = 0; i < arr.length; i++) {
         if(!(arr[i] instanceof BindableVSAssembly)) {
            continue;
         }

         BindableVSAssembly dassembly = (BindableVSAssembly) arr[i];

         if(!Tool.equals(dassembly.getTableName(), table)) {
            continue;
         }

         if(dassembly.isStandalone()) {
            set.add(dassembly.getAssemblyEntry());
         }
      }

      return set;
   }

   /**
    * Process the association of {@code sassembly} and the selection assemblies related to it.
    *
    * @param sassembly the specified selection viewsheet assembly.
    * @param clist     the specified changed assembly list.
    */
   private void processAssociation(AssociatedSelectionVSAssembly sassembly,
                                   ChangedAssemblyList clist, boolean initing,
                                   Set<String> scopied)
      throws Exception
   {
      if(disposed) {
         return;
      }

      /// map of table -> ref name -> selection
      final Map<String, Map<String, Collection<Object>>> appliedSelections = new HashMap<>();
      final Map<String, Map<String, Collection<Object>>> allSelections = new HashMap<>();
      String table = sassembly.getSelectionTableName();

      final SelectionVSAssembly[] sarr =
         SelectionVSUtil.getRelatedSelectionAssemblies(sassembly).toArray(new SelectionVSAssembly[0]);

      selectionTS = System.currentTimeMillis();
      long myTS = selectionTS;
      // fix bug1315540760520, if Measure or Formula is invaild, popup exception
      checkMeasureAndFormula(table);
      boolean singleSelectionReset = false;

      // requires to reset selection? reset the selections of the
      // associated selection assemblies, which are not directly
      // depended on by this selection assembly (cascade selection)
      if(isAssociationEnabled()) {
         final Set<SelectionVSAssembly> assembliesToReset =
            SelectionVSUtil.getNonNeighborAssembliesThatNeedReset(sassembly);

         for(SelectionVSAssembly selectionVSAssembly : assembliesToReset) {
            if(scopied.contains(selectionVSAssembly.getName())) {
               continue;
            }

            boolean changed = selectionVSAssembly.resetSelection();

            if(changed) {
               outputDataChanged(selectionVSAssembly.getAssemblyEntry(), clist, true, initing);
               final AssemblyInfo info = selectionVSAssembly.getInfo();

               if(info instanceof SelectionVSAssemblyInfo && ((SelectionVSAssemblyInfo) info).isSingleSelection()) {
                  singleSelectionReset = true;
               }
            }
         }

         // After resetting non-neighbor assemblies above, there may exist some tree neighbor
         // assemblies that also need to be reset.
         final Set<SelectionTreeLevelTuple> treeNeighborsToReset =
            SelectionVSUtil.getNeighborTreesThatNeedReset(sassembly);

         for(SelectionTreeLevelTuple treeNeighborTuple : treeNeighborsToReset) {
            final SelectionTreeVSAssembly treeAssembly = treeNeighborTuple.getTree();

            if(scopied.contains(treeAssembly.getName())) {
               continue;
            }

            boolean changed = treeAssembly.deselect(treeNeighborTuple.getLevel());

            if(changed) {
               outputDataChanged(treeAssembly.getAssemblyEntry(), clist, true, initing);
               final AssemblyInfo info = treeAssembly.getInfo();

               if(info instanceof SelectionVSAssemblyInfo && ((SelectionVSAssemblyInfo) info).isSingleSelection()) {
                  singleSelectionReset = true;
               }
            }
         }
      }

      /**
       * Bug #8281, If selection list binding hide column, metadata key is null and
       * will return null metadata, if direct return, the selection list value is error,
       * so use the null metadata to create empty selection value for selection list.
      if(metadata == null) {
         return;
      }

      metadata = (TableMetaData) metadata.clone();
      */
      // here we sort selection assemblies to apply dependency properly
      Set<String> set = new HashSet<>();
      set.add(sassembly.getName());
      Tool.mergeSort(sarr, new SelectionComparator(getViewsheet(), set));

      // this was apparently put in to deal with some kind of selection values out of sync
      // with underlying table. but it causes each selection list to be refreshed twice.
      // after experimenting different filter/parameter on subtable of mirror, it's unclear
      // under what circumstance this is needed. we can restore this for more narrow
      // condition in the future if this proves to be needed.
      //refreshSelectionExistence(sarr);

      if(sassembly.isEnabled()) {
         sassembly.getSelection(appliedSelections, true);
         sassembly.getSelection(allSelections, false);
      }

      for(SelectionVSAssembly assembly : sarr) {
         if(assembly.equals(sassembly)) {
            continue;
         }

         // for other assemblies, we should get all selected values regardless
         // of whether they were excluded so the exclusion can be reset from
         // the new selections of this (changed) selection
         if(assembly.isEnabled()) {
            assembly.getSelection(appliedSelections, false);
            assembly.getSelection(allSelections, false);
         }
      }

      Set<AssemblyEntry> dset = getStandaloneDataAssemblies(vs, table);
      int pos = getSelectionReadyPosition(sarr);

      // add pending
      for(int i = 0; i < sarr.length; i++) {
         AssemblyEntry entry = sarr[i].getAssemblyEntry();

         if(!clist.getPendingList().contains(entry) &&
            !clist.getProcessedList().contains(entry))
         {
            clist.getPendingList().add(entry);
         }
      }

      boolean openVS = Boolean.TRUE.equals(VSUtil.OPEN_VIEWSHEET.get());
      int autoSelectFirstMaxIndex = -1;

      for(int i = sarr.length - 1; openVS && i >= 0; i--) {
         final AssemblyInfo info = sarr[i].getInfo();

         if(info instanceof SelectionVSAssemblyInfo && ((SelectionVSAssemblyInfo) info).isSelectFirstItem()) {
            autoSelectFirstMaxIndex = i;
            break;
         }
      }

      // the applied selections each assembly was last evaluated against, see
      // reevaluateStaleAssociations()
      final List<Map<String, Map<String, Set<Object>>>> evaluatedInputs =
         new ArrayList<>(Collections.nCopies(sarr.length, null));

      for(int i = 0; i < sarr.length; i++) {
         if(isCancelled(myTS)) {
            return;
         }

         final SelectionVSAssembly selectionVSAssembly = sarr[i];
         evaluatedInputs.set(i, getAssociationInput(selectionVSAssembly, appliedSelections));
         refreshSelectionValue(selectionVSAssembly, appliedSelections, allSelections, clist);

         // table is ready to execute now
         if(i == pos && clist.isBreakable()) {
            // postpone the refresh process of bindable assemblies after refreshing the
            // selection assembly to apply the selection which changed by script in property dialog.
            if(!clist.isObjectPropertyChanged() ||
               selectionVSAssembly.getVSAssemblyInfo().getScript() == null)
            {
               // apply immature but valid condition list
               refreshRuntimeConditionList(table, isUnsupportedSelection(selectionVSAssembly), new HashSet<>());

               for(AssemblyEntry entry : dset) {
                  dmap.removeAll(entry.getName());
                  dKeyMap.removeAll(entry.getName());
                  tmap.put(entry.getName(), System.currentTimeMillis());
                  vset.remove(entry.getName());
                  images.remove(entry.getName());
                  painters.remove(entry.getName());
                  clearGraph(entry.getName());
                  syncFormData(entry.getName());
                  clist.addReady(entry, false);
               }
            }

            if(dset.size() > 0 && !isSafariOniOS && !singleSelectionReset &&
               autoSelectFirstMaxIndex < 0 && !isCancelled(myTS))
            {
               clist.fireReadyEvent();
            }
         }

         // @by davyc, wrong logic, fix bug1362555902671, the following
         // logic should be moved to SelectionListVSAQuery
         /*
         // fix bug1352718583196, the default value of single selecion value
         // will be set after refreshSelectionValue,
         // so should re-get all_selections and applied_selections here,
         // then the others can apply the selection
         if(sarr[i].equals(sassembly) && sarr[i].isEnabled()) {
            sarr[i].getSelection(applied_selections, false);
            sarr[i].getSelection(all_selections, false);
         }
         */

         // if a new selection is applied during processing a previous
         // selection, we can abandon the processing to free up database
         if(selectionTS != myTS) {
            break;
         }

         // selection is ready to execute now
         if(clist.isBreakable() && i > 0 && !singleSelectionReset && autoSelectFirstMaxIndex < 0) {
            clist.addReady(selectionVSAssembly.getAssemblyEntry(), i >= pos);
         }
      }

      if(selectionTS == myTS) {
         boolean addReady = clist.isBreakable() && !singleSelectionReset &&
            autoSelectFirstMaxIndex < 0;

         if(!reevaluateStaleAssociations(sarr, evaluatedInputs, appliedSelections,
                                         allSelections, clist, myTS, addReady, pos))
         {
            return;
         }
      }

      if(selectionTS == myTS && (singleSelectionReset || autoSelectFirstMaxIndex >= 0)) {
         int refreshSelectionUpToIndex = -1;

         if(singleSelectionReset) {
            for(int i = sarr.length - 1; i >= 0; i--) {
               final AssemblyInfo info = sarr[i].getInfo();

               if(info instanceof SelectionVSAssemblyInfo &&
                  singleSelectionReset && ((SelectionVSAssemblyInfo) info).isSingleSelection())
               {
                  refreshSelectionUpToIndex = i;
                  break;
               }
            }
         }

         if(autoSelectFirstMaxIndex >= 0) {
            refreshSelectionUpToIndex = Math.max(refreshSelectionUpToIndex, autoSelectFirstMaxIndex + 1);
         }

         for(int i = 0; i < sarr.length && i < refreshSelectionUpToIndex; i++) {
            final SelectionVSAssembly selectionVSAssembly = sarr[i];
            refreshSelectionValue(selectionVSAssembly, appliedSelections, allSelections, clist);
            refreshRuntimeConditionList(table, isUnsupportedSelection(selectionVSAssembly),
                                        new HashSet<>());

            if(clist.isBreakable()) {
               clist.addReady(selectionVSAssembly.getAssemblyEntry(), i >= pos);
            }
         }

         for(int i = refreshSelectionUpToIndex; i < sarr.length; i++) {
            if(clist.isBreakable()) {
               clist.addReady(sarr[i].getAssemblyEntry(), i >= pos);
            }
         }
      }
      else if(selectionTS == myTS) {
         if(clist.isBreakable()) {
            clist.addReady(sarr[0].getAssemblyEntry(), true);
         }
      }
   }

   /**
    * Re-evaluate the selection assemblies whose association input changed after they were
    * evaluated in the pass of {@link #processAssociation}. An assembly evaluated later in the
    * pass removes its selected but excluded values from {@code appliedSelections}, so an
    * assembly evaluated before it computed its association states from selections that are no
    * longer applied (Bug #78080). Only the assemblies whose input actually changed are
    * evaluated again, against the same maps, until nothing changes. The number of rounds is
    * bounded because evaluating an assembly can also add selections back (single selection
    * auto-select, select first item).
    *
    * @param evaluatedInputs the input each assembly in {@code sarr} was last evaluated against.
    *
    * @return {@code false} if the processing was cancelled.
    */
   private boolean reevaluateStaleAssociations(
      SelectionVSAssembly[] sarr,
      List<Map<String, Map<String, Set<Object>>>> evaluatedInputs,
      Map<String, Map<String, Collection<Object>>> appliedSelections,
      Map<String, Map<String, Collection<Object>>> allSelections,
      ChangedAssemblyList clist, long myTS, boolean addReady, int pos) throws Exception
   {
      for(int round = 0; round < sarr.length; round++) {
         boolean changed = false;

         for(int i = 0; i < sarr.length; i++) {
            if(isCancelled(myTS)) {
               return false;
            }

            final Map<String, Map<String, Set<Object>>> input =
               getAssociationInput(sarr[i], appliedSelections);

            if(input.equals(evaluatedInputs.get(i))) {
               continue;
            }

            evaluatedInputs.set(i, input);
            refreshSelectionValue(sarr[i], appliedSelections, allSelections, clist);
            changed = true;

            if(selectionTS != myTS) {
               return true;
            }

            // the first assembly is added to the ready list at the end of processAssociation
            if(addReady && i > 0) {
               clist.addReady(sarr[i].getAssemblyEntry(), i >= pos);
            }
         }

         if(!changed) {
            return true;
         }
      }

      LOG.debug("Selection association did not converge in {} rounds", sarr.length);
      return true;
   }

   /**
    * Get the applied selections that the association values of a selection assembly are
    * computed from in {@link #getAssociatedValues}, by table and selection key.
    */
   private Map<String, Map<String, Set<Object>>> getAssociationInput(
      SelectionVSAssembly sassembly,
      Map<String, Map<String, Collection<Object>>> appliedSelections)
   {
      final Map<String, Map<String, Set<Object>>> input = new HashMap<>();

      if(!(sassembly instanceof AssociatedSelectionVSAssembly)) {
         return input;
      }

      final boolean idMode = sassembly instanceof SelectionTreeVSAssembly &&
         ((SelectionTreeVSAssembly) sassembly).isIDMode();

      for(String tableName : sassembly.getTableNames()) {
         final Map<String, Collection<Object>> tableSelections = appliedSelections.get(tableName);
         final Map<String, Collection<Object>> tmap =
            tableSelections == null ? new HashMap<>() : new HashMap<>(tableSelections);

         if(!idMode) {
            removeNeighborSelections(sassembly, tmap);
         }

         final Map<String, Set<Object>> tableInput = new HashMap<>();

         for(Map.Entry<String, Collection<Object>> entry : tmap.entrySet()) {
            if(entry.getValue() != null && !entry.getValue().isEmpty()) {
               tableInput.put(entry.getKey(), new HashSet<>(entry.getValue()));
            }
         }

         input.put(tableName, tableInput);
      }

      return input;
   }

   /**
    * Process shared filters within this sandbox and sandbox children, based on
    * the state of the provided assembly. If processChange is true, then this
    * method will perform processChange on each shared filter that matches.
    * Otherwise the assemblies that have shared filters applied will be added
    * to the clist SelectionList for future processing. (See
    * the recursive method: processSelections)
    *
    * @param fassembly     the specified source assembly.
    * @param clist         the change list to add modified assemblies to
    * @param processChange <tt>true</tt> to call processChange on each changed
    *                      selections, <tt>false</tt>should be used when already
    *                      in a processChange stack/context.
    * @return <tt>true</tt> if assemblies are changed
    */
   public boolean processSharedFilters(VSAssembly fassembly,
                                       ChangedAssemblyList clist,
                                       boolean processChange)
      throws Exception
   {
      // @davidd, Method moved from RuntimeViewsheet in v11.4b r39236.
      String filterId = vs.getViewsheetInfo().getFilterID(fassembly.getName());
      return processSharedFilters(fassembly, filterId, clist, processChange);
   }

   public boolean processSharedFilters(VSAssembly fassembly,
                                       String filterId,
                                       ChangedAssemblyList clist,
                                       boolean processChange)
      throws Exception
   {
      // Check whether this filter has already been processed
      if(filterId != null && clist != null && clist.isShareFilterProcessed(filterId)) {
         return false;
      }

      clist = clist == null ? new ChangedAssemblyList() : clist;

      if(filterId != null) {
         clist.setShareFilterProcessed(filterId);
      }

      // Always process shared filters from the root box
      ViewsheetSandbox[] boxes = root.getSandboxes();
      boolean result = false;

      for(ViewsheetSandbox box : boxes) {
         result |= box.applySharedFilters(fassembly, filterId, clist, processChange);
      }

      return result;
   }

   /**
    * Applies the shared filter on assemblies within this sandbox, based on
    * state and filterID of the provided assembly.
    *
    * @param fassembly     the specified source assembly.
    * @param clist         the change list to add modified assemblies to
    * @param processChange <tt>true</tt> to call processChange on each changed
    *                      selections, <tt>false</tt>should be used when already
    *                      in a processChange stack/context.
    * @return <tt>true</tt> if assemblies are changed
    */
   private boolean applySharedFilters(VSAssembly fassembly,
                                      String filterId,
                                      ChangedAssemblyList clist,
                                      boolean processChange)
      throws Exception
   {
      boolean result = false;

      List<VSAssembly> tassemblies =
         VSUtil.getSharedVSAssemblies(getViewsheet(), fassembly, filterId);

      for(VSAssembly tassembly : tassemblies) {
         int hint = VSAssembly.NONE_CHANGED;

         if(tassembly instanceof SelectionVSAssembly) {
            hint = processSharedSelection(tassembly, fassembly);
         }
         else if(tassembly instanceof InputVSAssembly) {
            hint = VSUtil.copySelectedValues((InputVSAssembly) tassembly,
               (InputVSAssembly) fassembly);

            // setting value in 'parameter' so if it's referenced in onload, it would have
            // up-to-date value (48754).
            if(tassembly instanceof SingleInputVSAssembly) {
               getVariableTable().put(tassembly.getName(),
                                      ((SingleInputVSAssembly) tassembly).getSelectedDataObject());
            }
            else if(tassembly instanceof CompositeInputVSAssembly) {
               getVariableTable().put(tassembly.getName(),
                                      ((CompositeInputVSAssembly) tassembly).getSelectedObjects());
            }
         }

         // @by davidd, If the from and to assemblies come from different
         // viewsheets, then we force processing. Otherwise the
         // clist.selectionList would have entries of other viewsheets.
         // Note: when fassembly is dispatched to a remote cluster node via Ignite,
         // VSAssemblyInfo.vs is transient and getViewsheet() returns null. The null
         // comparison (null != tassembly.getViewsheet()) is always true, which is the
         // correct behavior — cross-viewsheet filters always require forced processing.
         if(fassembly.getViewsheet() != tassembly.getViewsheet()) {
            processChange = true;
         }

         // @by davidd, Only bound SelectionVSAssemblies get their view
         // processed. Force VIEW_CHANGED here, until we refactor the
         // Selection-centric approach of processSelections().
         if((hint & VSAssembly.OUTPUT_DATA_CHANGED) ==
            VSAssembly.OUTPUT_DATA_CHANGED)
         {
            hint |= VSAssembly.VIEW_CHANGED;
         }

         if(processChange) {
            // Use a temporary clist, so that processChange doesn't add
            // entries to "flow control" data structures (like selectionList).
            ChangedAssemblyList tempclist = new ChangedAssemblyList(false);

            // Copy the processed filters so they are not re-executed.
            tempclist.mergeFilters(clist);

            // @by davidd, Calling processChange within the tassemblies loop is
            // probably undesirable. For example, onLoad would be called
            // for each shared assembly.
            // I left it here for consistency with how it was done before
            processChange(tassembly.getAbsoluteName(), hint, tempclist);

            // @by davidd, BACKGROUND INFO: The ChangedAssemblyList data
            // structure contains data that controls the behavior of
            // processChange as well as data that controls the behavior of
            // VSEventUtil.execute. It is important that calls to processChange
            // provide a "clean" clist. It is also important that the changes
            // made to the execute-related data is kept.

            // Afterwards, merge back the execute related data from the clist.
            clist.mergeFilters(tempclist);
            clist.mergeCore(tempclist);
         }
         else {
            // Add this updated assembly to the list of changed Selections
            // to get process within the processChange0 recursion.
            if((hint & VSAssembly.OUTPUT_DATA_CHANGED) == VSAssembly.OUTPUT_DATA_CHANGED &&
               tassembly instanceof SelectionVSAssembly)
            {
               clist.getSelectionList().add(tassembly.getAssemblyEntry());
            }

            // @by davidd bug1368187136016, The hint is lost after returning,
            // be sure to process it here.
            AssemblyEntry entry = tassembly.getAssemblyEntry();

            try {
               if(tassembly instanceof SelectionVSAssembly) {
                  schanged.set(Boolean.TRUE);
               }

               if((hint & VSAssembly.INPUT_DATA_CHANGED) != 0) {
                  inputDataChanged(entry, clist, true, false, true);
               }

               if((hint & VSAssembly.OUTPUT_DATA_CHANGED) != 0) {
                  outputDataChanged(entry, clist, true, false);
               }

               if((hint & VSAssembly.VIEW_CHANGED) != 0) {
                  viewChanged(entry, clist, true, false, true);
               }

               if((hint & VSAssembly.DETAIL_INPUT_DATA_CHANGED) != 0) {
                  detailInputDataChanged(entry, clist);
               }
            }
            finally {
               schanged.set(null);
            }
         }

         result = result || (hint & VSAssembly.OUTPUT_DATA_CHANGED) ==
            VSAssembly.OUTPUT_DATA_CHANGED;
      }

      return result;
   }

   /**
    * Process shared selection.
    *
    * @param tassembly the target assembly
    * @param sassembly the source assembly
    * @return change state, see VSAssembly constants
    */
   public static int processSharedSelection(VSAssembly tassembly, VSAssembly sassembly) {
      int hint = 0;

      if(tassembly instanceof TimeSliderVSAssembly) {
         if(sassembly instanceof TimeSliderVSAssembly) {
            final TimeSliderVSAssembly targetSlider = (TimeSliderVSAssembly) tassembly;
            final TimeSliderVSAssembly sourceSlider = (TimeSliderVSAssembly) sassembly;

            final SelectionList intersection = targetSlider.getSelectionIntersection(sourceSlider);

            if(intersection != null) {
               hint = targetSlider.setStateSelectionList(intersection);

               boolean upperInclusive = targetSlider.getUpperInclusiveValue();
               int selectedCount = 0;

               for(SelectionValue val : targetSlider.getSelectionList().getSelectionValues()) {
                  if(val.isSelected()) {
                     selectedCount++;
                  }
               }

               ((TimeSliderVSAssembly) tassembly).setLengthValue(
                  upperInclusive ? Math.max(0, selectedCount - 1) : selectedCount);
            }
         }
      }
      else if(tassembly instanceof StateSelectionListVSAssembly) {
         SelectionList oslist = ((StateSelectionListVSAssembly) sassembly).getStateSelectionList();
         SelectionList slist = oslist == null ? null : (SelectionList) oslist.clone();

         // @by: ChrisSpagnoli bug1397460287828 #4 2014-8-19
         // Cannot simply set the target selections equal to the source assemblies,
         // instead have to to source selections add any selected target assemblies
         // which do not appear in the list of source values.
         SelectionList sourceList = ((StateSelectionListVSAssembly) sassembly).getSelectionList();
         SelectionList targetList = ((StateSelectionListVSAssembly) tassembly).getStateSelectionList();

         if(sourceList != null && targetList != null) {
            final SelectionValue[] sourceAllValuesList = sourceList.getSelectionValues();
            final SelectionValue[] targetSelectedList = targetList.getSelectionValues();

            // traverse list which is selected in target,
            for(SelectionValue t : targetSelectedList) {
               boolean foundFlag = false;

               // then traverse all possible source values,
               for(SelectionValue s : sourceAllValuesList) {
                  // if that target value is already in the source list, do nothing...
                  if(s.getLabel().equalsIgnoreCase(t.getLabel())) {
                     foundFlag = true;
                     break;
                  }
               }

               // but if it is missing, then have to add it
               if(!foundFlag && slist != null) {
                  slist.addSelectionValue(t);
               }
            }
         }

         if(noSelectionValues(sassembly, tassembly)) {
            return hint;
         }

         // before using the source selection list to set the target selection list.
         hint = ((StateSelectionListVSAssembly) tassembly).setStateSelectionList(slist);
      }
      else {
         hint = ((SelectionVSAssembly) tassembly).copyStateSelection(
            (SelectionVSAssembly) sassembly);
      }

      return hint;
   }

   private static boolean noSelectionValues(VSAssembly tassembly, VSAssembly sassembly) {
      String stable = sassembly.getTableName();
      String ttable = tassembly.getTableName();

      if(stable == null || !stable.startsWith("___inetsoft_cube_") ||
         ttable == null || !ttable.startsWith("___inetsoft_cube_"))
      {
         return false;
      }

      SelectionList slist = ((StateSelectionListVSAssembly) sassembly).getStateSelectionList();
      SelectionList tlist = ((StateSelectionListVSAssembly) tassembly).getSelectionList();

      for(int i = 0; i < slist.getSelectionValueCount(); i++) {
         String svalue = slist.getSelectionValue(i).getValue();

         for(int j = 0; j < tlist.getSelectionValueCount(); j++) {
            String tvalue = tlist.getSelectionValue(j).getValue();

            if(Tool.equals(svalue, tvalue)) {
               return false;
            }
         }
      }

      return true;
   }

   /**
    * Check the measure and the formula is valid,
    * if invalid, throw RuntimeException.
    */
   private void checkMeasureAndFormula(String table) {
      Worksheet ws = getWorksheet();
      AbstractTableAssembly tassembly = (AbstractTableAssembly) ws.getAssembly(table);
      SelectionVSAssembly[] sarr = getSelectionVSAssemblies(table);
      ColumnSelection columns = tassembly.getColumnSelection();

      for(SelectionVSAssembly assembly0 : sarr) {
         if(!(assembly0.getInfo() instanceof SelectionBaseVSAssemblyInfo)) {
            continue;
         }

         SelectionBaseVSAssemblyInfo info =
            (SelectionBaseVSAssemblyInfo) assembly0.getInfo();
         String measureVal = info.getMeasureValue();
         String measure = info.getMeasure();
         DataRef ref = columns.getAttribute(measure);

         if((measureVal != null && measureVal.length() > 0 && measure == null) ||
            (measure != null && measure.length() > 0 && ref == null))
         {
            measure = measure != null ? measure : measureVal;
            throw new ColumnNotFoundException(
               Catalog.getCatalog().getString(
                  "common.viewsheet.measureInvalid", measure));
         }

         String formulaValue = info.getFormulaValue();
         String formula = info.getFormula();

         if(formulaValue != null && formula == null) {
             throw new MessageException(Catalog.getCatalog().getString(
                  "common.viewsheet.aggrInvalid", formulaValue));
         }
      }
   }

   /**
    * Get the position where selection is ready. Then we may start to execute
    * data viewsheet assembly at this position.
    * @param arr the specified selection arr.
    * @return the position where selection is ready.
    */
   private int getSelectionReadyPosition(SelectionVSAssembly[] arr) {
      // special is used to process association for calendar, map and
      // range slider. The special selection do not know whether to reset
      // the other selections or not when its selection state changed, so
      // we delay the ready position for association process to fix selection
      boolean special = false;
      int max = -1;
      String tname = arr.length == 0 ? null : arr[0].getTableName();
      Worksheet ws = getWorksheet();
      Assembly assembly = ws == null || tname == null ? null : ws.getAssembly(tname);
      TableAssembly tassembly = assembly instanceof TableAssembly ? (TableAssembly) assembly : null;
      boolean cube = tassembly != null && AssetUtil.isCubeTable(tassembly);

      // for cube, only mature condition list is supported
      if(cube) {
         return arr.length;
      }

      for(int i = arr.length - 1; i >= 1; i--) {
         if(!(arr[i] instanceof AssociatedSelectionVSAssembly)) {
            if(arr[i].isEnabled() && arr[i].containsSelection()) {
               special = true;
            }

            continue;
         }

         AssociatedSelectionVSAssembly aselection = (AssociatedSelectionVSAssembly) arr[i];
         // if a selection list has selected items, the items may change after selection
         // list is updated. it could be because the items is not in the new data, or
         // if metadata is used (and selected) in design time
         boolean mayChg = aselection.containsSelection();

         if(mayChg) {
            max = i + 1;
            break;
         }
      }

      for(int i = arr.length - 1; special && i >= 1; i--) {
         if(!(arr[i] instanceof AssociatedSelectionVSAssembly)) {
            continue;
         }

         AssociatedSelectionVSAssembly aselection = (AssociatedSelectionVSAssembly) arr[i];

         if(aselection.containsSelection()) {
            max = Math.max(max, i + 1);
            break;
         }
      }

      if(max >= 0) {
         return max;
      }
      else {
         return arr.length > 0 ? 1 : 0;
      }
   }

   /**
    * Refresh the selection value of a selection viewsheet assembly.
    *
    * @param sassembly         the specified selection viewsheet assembly.
    * @param appliedSelections selections that are used in condition.
    * @param allSelections     all selections including ones that are excluded.
    * @param clist             the changed assembly list
    */
   private void refreshSelectionValue(
      SelectionVSAssembly sassembly,
      Map<String, Map<String, Collection<Object>>> appliedSelections,
      Map<String, Map<String, Collection<Object>>> allSelections,
      ChangedAssemblyList clist) throws Exception
   {
      if(disposed) {
         return;
      }

      if(!(sassembly instanceof AssociatedSelectionVSAssembly)) {
         return;
      }

      Object data = getData(sassembly.getName());

      if(data == null) {
         AssociatedSelectionVSAssembly asassembly = (AssociatedSelectionVSAssembly) sassembly;
         asassembly.setSelectionList(null);
         asassembly.setStateSelectionList(null);

         return;
      }

      boolean IDMode = sassembly instanceof SelectionTreeVSAssembly && ((SelectionTreeVSAssembly) sassembly).isIDMode();
      final SelectionMeasureAggregation measureAggregation = new SelectionMeasureAggregation(IDMode);
      final Map<String, Set<Object>> values = new HashMap<>();

      for(String tableName : sassembly.getTableNames()) {
         final TableMetaData metadata = getTableMetaDataFromTable(tableName);

         final Map<String, Collection<Object>> tableAppliedSelections =
            appliedSelections.computeIfAbsent(tableName, (k) -> new HashMap<>());
         final Map<String, Set<Object>> tableValues =
            getAssociatedValues(sassembly, metadata, tableAppliedSelections, measureAggregation);

         for(Map.Entry<String, Set<Object>> entry : tableValues.entrySet()) {
            final Set<Object> vset = values.putIfAbsent(entry.getKey(), entry.getValue());

            if(vset != null) {
               vset.addAll(entry.getValue());
            }
         }
      }

      SelectionVSAQuery query = (SelectionVSAQuery) VSAQuery.createVSAQuery(
         this, sassembly, DataMap.NORMAL);
      // if a value is on the associated list, and it's excluded in the
      // selection, it means it has just become associated with a new selection
      // and should no longer be excluded

      XTable table = !(data instanceof XTable) ? null : (XTable) data;
      // updateBounds is called in refreshSelectionValue->checkAndRunCalcFieldMeasureQuery
      // don't call it here or it will double the values
      //measureAggregation.updateBounds();
      query.refreshSelectionValue(table, allSelections, appliedSelections, values,
                                  measureAggregation);
      viewChanged(sassembly.getAssemblyEntry(), clist, false, false, true);
   }

   /**
    * Get the table meta data for a table assembly.
    *
    * @param tname table assembly name.
    */
   private TableMetaData getTableMetaDataFromTable(String tname) throws Exception {
      return metarep.getTableMetaDataFromTable(tname);
   }

   /**
    * Get the table meta data for a selection assembly.
    * @param sname selection assembly name.
    */
   public TableMetaData getTableMetaData(String sname) throws Exception {
      return metarep.getTableMetaData(sname);
   }

   /**
    * Get the selection viewsheet assemblies have the same table target.
    * @param table the name of the specified table assembly.
    * @return the selection viewsheet assemblies.
    */
   public SelectionVSAssembly[] getSelectionVSAssemblies(String table) {
      return SelectionVSUtil.getDependingSelectionAssemblies(vs, table)
         .toArray(new SelectionVSAssembly[0]);
   }

   /**
    * Get associated values of a selection viewsheet assembly.
    *
    * @param sassembly          the specified selection viewsheet assembly.
    * @param metadata           the specified table metadata.
    * @param selections         the specified selection map.
    * @param measureAggregation selection measure aggregation.
    */
   private Map<String, Set<Object>> getAssociatedValues(
      SelectionVSAssembly sassembly,
      TableMetaData metadata,
      Map<String, Collection<Object>> selections,
      SelectionMeasureAggregation measureAggregation) throws Exception
   {
      DataRef[] refs = sassembly.getDataRefs();
      List<DataRef> datarefs = new ArrayList<>();
      Map<String, Set<Object>> values = new HashMap<>();

      if(metadata != null) {
         Map<String, Collection<Object>> tmap = new HashMap<>(selections);
         SelectionBaseVSAssemblyInfo info = (SelectionBaseVSAssemblyInfo) sassembly.getInfo();
         String measure = info.getMeasure();
         String formula = info.getFormula();
         CalculateRef calcField = vs.getCalcField(info.getTableName(), measure);

         // if aggregate calc, no further aggregation is performed. (53320)
         if(calcField != null && !calcField.isBaseOnDetail()) {
            formula = "Max";
         }

         String aggr = (measure != null && formula != null) ? formula + "(" + measure + ")" : null;
         final String selkey;

         if(!isAssociationEnabled()) {
            // no association, return empty set
            if(measure == null || formula == null) {
               return new HashMap<>();
            }
         }

         if(sassembly instanceof SelectionTreeVSAssembly &&
            ((SelectionTreeVSAssembly) sassembly).isIDMode())
         {
            selkey = ((SelectionTreeVSAssembly) sassembly).getID();
            DataRef tref = ((SelectionTreeVSAssembly) sassembly).getDataRef(selkey);

            if(tref != null) {
               datarefs.add(tref);
            }

            // don't pass tmap (selections) otherwise only the selected items will have
            // measures calculated
            metadata.getAssociatedValues(sassembly.getName(), new HashMap<>(), refs, aggr,
                                         measureAggregation);
         }
         else {
            selkey = VSUtil.getSelectionKey(refs);
            removeNeighborSelections(sassembly, tmap);
         }

         final Set<Object> vset = metadata.getAssociatedValues(
            sassembly.getName(), tmap,
            !datarefs.isEmpty() ? datarefs.toArray(new DataRef[] {}) : refs,
            aggr, measureAggregation);

         values.put(selkey, vset);
      }

      return values;
   }

   /**
    * Remove the selections of neighbors of {@code sassembly} from {@code selections}.
    *
    * @param sassembly  the selection assembly
    * @param selections the map of selections.
    */
   private void removeNeighborSelections(
      SelectionVSAssembly sassembly,
      Map<String, Collection<Object>> selections)
   {
      final DataRef[] refs = sassembly.getDataRefs();
      final String[] refNames = Arrays.stream(refs)
         .map(DataRef::getName)
         .toArray(String[]::new);
      final Iterator<String> iterator = selections.keySet().iterator();

      while(iterator.hasNext()) {
         final String key = iterator.next();
         String suffix = null;

         if(key.startsWith(SelectionVSAssembly.SELECTION_PATH)) {
            suffix = key.substring(SelectionVSAssembly.SELECTION_PATH.length());
         }

         if(suffix != null) {
            final String[] keyRefNames = VSUtil.parseSelectionKey(suffix);
            boolean matches = true;

            for(int i = 0; i < refNames.length && i < keyRefNames.length; i++) {
               if(!refNames[i].equals(keyRefNames[i])) {
                  matches = false;
                  break;
               }
            }

            if(matches) {
               iterator.remove();
            }
         }
      }

      if(refs.length > 0) {
         selections.remove(refs[0].getName());
      }
   }

   /**
    * Process the view changed event.
    * @param entry the specified assembly entry.
    * @param clist the changed assembly list.
    * @param execOutput true to execute output query.
    */
   private void viewChanged(AssemblyEntry entry, ChangedAssemblyList clist,
                            boolean rselection, boolean initing,
                            boolean execOutput)
      throws Exception
   {
      if(disposed) {
         return;
      }

      boolean ready = clist.getReadyList().contains(entry) ||
         clist.getProcessedList().contains(entry);
      Assembly assembly = vs.getAssembly(entry);

      if(assembly != null) {
         AssemblyInfo info = assembly.getInfo();

         if(info instanceof RangeOutputVSAssemblyInfo) {
            ((RangeOutputVSAssemblyInfo) info).setDefaultValues(true);
         }
      }

      if(!ready) {
         vset.remove(entry.getName());
         images.remove(entry.getName());
         painters.remove(entry.getName());
         clearGraph(entry.getName());
         dmap.remove(entry.getName(), DataMap.VSTABLE);
         dKeyMap.remove(entry.getName(), DataMap.VSTABLE);
      }

      if(!clist.getViewList().contains(entry)) {
         clist.getViewList().add(entry);
      }

      // view might depend on view
      AssemblyRef[] refs = vs.getViewDependings(entry);

      for(int i = 0; i < refs.length; i++) {
         if(refs[i].getType() == AssemblyRef.VIEW && !refs[i].getEntry().equals(entry)) {
            viewChanged(refs[i].getEntry(), clist, rselection, initing, execOutput);
         }
         else if(refs[i].getType() == AssemblyRef.INPUT_DATA) {
            inputDataChanged(refs[i].getEntry(), clist, rselection, initing, execOutput);
         }
      }
   }

   /**
    * Process the output data change event.
    * @param entry the specified assembly entry.
    * @param clist the changed assembly list.
    * @param rselection <tt>true</tt> to reset selection, <tt>false</tt>
    * otherwise.
    * @param initing <tt>true</tt> if initing the viewsheet.
    */
   private void outputDataChanged(AssemblyEntry entry,
                                  ChangedAssemblyList clist,
                                  boolean rselection, boolean initing)
      throws Exception
   {
      outputDataChanged(entry, clist, rselection, initing, true);
   }

   /**
    * Process the output data change event.
    * @param entry the specified assembly entry.
    * @param clist the changed assembly list.
    * @param rselection <tt>true</tt> to reset selection, <tt>false</tt>
    * otherwise.
    * @param initing <tt>true</tt> if initing the viewsheet.
    * @param triggerSelf true to trigger self changed.
    */
   private void outputDataChanged(AssemblyEntry entry,
                                  ChangedAssemblyList clist,
                                  boolean rselection, boolean initing,
                                  boolean triggerSelf)
      throws Exception
   {
      outputDataChanged(
         entry, clist, rselection, initing, triggerSelf, null, vs.getScriptDependings());
   }

   /**
    * Process the output data change event.
    * @param entry the specified assembly entry.
    * @param clist the changed assembly list.
    * @param rselection <tt>true</tt> to reset selection, <tt>false</tt>
    * otherwise.
    * @param initing <tt>true</tt> if initing the viewsheet.
    * @param triggerSelf true to trigger self changed.
    */
   private void outputDataChanged(AssemblyEntry entry, ChangedAssemblyList clist,
                                  boolean rselection, boolean initing, boolean triggerSelf,
                                  Map<AssemblyEntry, Boolean> inputChangeMap,
                                  Map<AssemblyEntry, Set<AssemblyRef>> scriptDependencies)
      throws Exception
   {
      if(disposed) {
         return;
      }

      Assembly assembly = vs.getAssembly(entry);
      boolean selection = assembly instanceof SelectionVSAssembly;

      // input viewsheet assembly? modify the value in the cell
      // of the target embedded table
      if(assembly instanceof InputVSAssembly) {
         InputVSAssembly iassembly = (InputVSAssembly) assembly;
         new InputVSAQuery(this, iassembly.getAbsoluteName()).resetEmbeddedData(initing);
         updateAssembly(iassembly);
         refreshVariable(iassembly, initing, clist);
      }
      // selection viewsheet assembly? let's process it later
      else if(selection) {
         if(!clist.getSelectionList().contains(entry)) {
            clist.getSelectionList().add(entry);
         }

         if(wbox != null) {
            Hashtable<String, SelectionVSAssembly> vt = wbox.getSelections();
            vt.put(assembly.getName(), ((SelectionVSAssembly) assembly));
            wbox.refreshSelections(vt);
         }
      }
      // embedded table assembly? set embedded data
      else if(assembly instanceof EmbeddedTableVSAssembly && triggerSelf) {
         EmbeddedTableVSAssembly eassembly = (EmbeddedTableVSAssembly) assembly;
         EmbeddedTableVSAQuery query = new EmbeddedTableVSAQuery(this, eassembly.getName(), false);
         query.setEmbeddedData();
         inputDataChanged(
            eassembly.getAssemblyEntry(), clist, rselection, initing, true, false, inputChangeMap,
            scriptDependencies);
      }
      // @by davyc, for container, update dynamic values of enable
      else if(assembly instanceof ContainerVSAssembly) {
         updateAssembly((VSAssembly) assembly, true);
      }

      if(!selection) {
         AssemblyRef[] refs = vs.getOutputDependings(entry);

         for(int i = 0; i < refs.length; i++) {
            if(refs[i].getType() == AssemblyRef.INPUT_DATA) {
               if(triggerSelf || !refs[i].getEntry().equals(entry)) {
                  if(!clist.isInputChangeProcessed(refs[i].getEntry())) {
                     inputDataChanged(
                        refs[i].getEntry(), clist, rselection, initing, true, false,
                        inputChangeMap, scriptDependencies);
                  }
               }
            }
            else if(refs[i].getType() == AssemblyRef.OUTPUT_DATA &&
               !refs[i].getEntry().equals(entry))
            {
               outputDataChanged(
                  refs[i].getEntry(), clist, rselection, initing, false, inputChangeMap,
                  scriptDependencies);
            }
            else if(refs[i].getType() == AssemblyRef.VIEW) {
               if(triggerSelf || !refs[i].getEntry().equals(entry)) {
                  viewChanged(refs[i].getEntry(), clist, rselection, initing, true);
               }
            }
         }
      }
   }

   /**
    * Refresh variable by target input assembly.
    *
    * @param iassembly the target input assembly.
    * @param initing  <tt>true</tt> if initing the viewsheet.
    * @throws Exception
    */
   private void refreshVariable(InputVSAssembly iassembly, boolean initing) throws Exception {
      refreshVariable(iassembly, initing, null);
   }

   /**
    * Refresh variable by target input assembly.
    *
    * @param iassembly the target input assembly.
    * @param initing  <tt>true</tt> if initing the viewsheet.
    * @throws Exception
    */
   private void refreshVariable(InputVSAssembly iassembly, boolean initing, ChangedAssemblyList clist)
      throws Exception
   {
      // During init, if the variable table already has a value for this assembly
      // (e.g. from hyperlink parameters), apply it to the assembly so it takes
      // effect as the default selected value.
      if(initing && wbox != null && !parametersApplied) {
         applyParameterToInput(iassembly);
      }

      Object cdata = null; // single value
      Object mdata = null; // multiple value (null or array)

      if(iassembly instanceof SingleInputVSAssembly) {
         cdata = ((SingleInputVSAssembly) iassembly).getSelectedDataObject();
      }
      // checkbox should always be array so script don't need to check for different types
      else if(iassembly instanceof CompositeInputVSAssembly) {
         mdata = ((CompositeInputVSAssembly) iassembly).getSelectedObjects();
      }
      else {
         throw new RuntimeException("Unsupported assembly found: " + iassembly);
      }

      String tname = iassembly.getBindingTargetName();
      VariableTable vt = wbox == null ? new VariableTable() : wbox.getVariableTable();

      if(wbox != null && tname != null) {
         Worksheet ws = getWorksheet();
         Assembly ass = ws.getAssembly(tname);

         if(ass instanceof EmbeddedTableAssembly) {
            EmbeddedTableAssembly eassembly = (EmbeddedTableAssembly) ass;
            // resolve the column from the current column selection instead of relying on
            // iassembly.getColumn(), which is only refreshed on a full sandbox reset and
            // may be stale if the binding was changed without reopening the viewsheet.
            // use the runtime column value so a variable or expression binding resolves
            // to the column it evaluates to instead of the literal $(var)/=expr text.
            String cname = iassembly.getRuntimeColumnValue();
            DataRef column = cname == null
               ? null : eassembly.getColumnSelection(false).getAttribute(cname);

            // a dynamic value that has not been executed yet resolves to null, fall back
            // to the column resolved by InputVSAssemblyInfo.update()
            if(column == null) {
               column = iassembly.getColumn();
            }

            int row = iassembly.getRow();

            if(column != null && row > 0) {
               XEmbeddedTable edata = eassembly.getEmbeddedData();
               int col = AssetUtil.findColumn(edata, column);

               if(col >= 0 && row < edata.getRowCount()) {
                  edata.setObject(row, col, cdata);
                  // if the embedded table is changed by input, any cached data
                  // depending on it should be cleared
                  AssetDataCache.getCache().removeCacheDependence(eassembly);
                  removeInputProcessed(eassembly.getAssemblyEntry(), clist);
               }
            }

            if(!initing) {
               EmbeddedTableVSAQuery.syncData(eassembly, vs);
            }
         }
         else if(ass instanceof VariableAssembly) {
            vt.put(tname, mdata == null ? cdata : mdata);
            removeStaleOwnNameKey(iassembly, vt, tname);

            applyComboBoxDateFormat(iassembly, vt, tname);
            wbox.refreshVariableTable(vt);
         }
         else {
            UserVariable[] uvars = ws.getAllVariables();

            for(UserVariable var : uvars) {
               if(var != null && tname.equals(var.getName())) {
                  vt.put(tname, mdata == null ? cdata : mdata);
                  removeStaleOwnNameKey(iassembly, vt, tname);
                  applyComboBoxDateFormat(iassembly, vt, tname);
                  break;
               }
            }

            wbox.refreshVariableTable(vt);
         }
      }
      else if(wbox != null) {
         vt.put(iassembly.getName(), mdata == null ? cdata : mdata);
         applyComboBoxDateFormat(iassembly, vt, iassembly.getName());
         wbox.refreshVariableTable(vt);
      }
   }

   /**
    * Drop the entry keyed by the input's own name once the input writes to a variable
    * target. It can only be a leftover from a refresh made while the input was unbound,
    * and applyParameterToInput() would otherwise re-apply it over the current value on
    * the next runtime reset. A passed parameter of that name was already consumed by
    * applyParameterToInput() at the top of refreshVariable(). (Bug #80215)
    */
   private static void removeStaleOwnNameKey(InputVSAssembly iassembly, VariableTable vt,
                                             String targetName)
   {
      String own = iassembly.getName();

      if(own != null && !own.equals(targetName)) {
         vt.remove(own);
      }
   }

   /**
    * If the variable table has a parameter value matching this input assembly's name,
    * apply it as the assembly's selected value with type coercion. This handles
    * hyperlink parameters defaulting matching input components in child viewsheets.
    *
    * <p><b>Variable table scope:</b> This method checks the variable table without
    * discriminating between genuine hyperlink parameters and other variables that
    * happen to share the same name (e.g. worksheet variables loaded by
    * {@code executeVariablesQuery}, or URL query parameters on a direct open).
    * For drill-down navigation the table is cleared before hyperlink parameters are
    * injected, so only explicit hyperlink parameters are present at this point.
    * For direct URL opens the table may also contain worksheet variables; if a
    * worksheet variable and an input assembly share the same local name the variable's
    * value will seed the assembly's initial selection. This is intentional: the two
    * are considered logically related (the assembly drives the variable through
    * {@link #refreshVariable(InputVSAssembly, boolean, ChangedAssemblyList)}),
    * so starting them in sync is the correct semantic.
    * Viewsheets where a worksheet variable and an unrelated input assembly share a
    * name by accident may observe unexpected initial selections as a result.
    * This does not apply to an input bound to a worksheet cell (table/column/row):
    * for that binding type the assembly's own name is never a legitimate variable-table
    * key (see the early return below), so there is no such collision to worry about. (#80020)
    */
   private void applyParameterToInput(InputVSAssembly iassembly) {
      if(wbox == null) {
         return;
      }

      // A cell-bound input (table/column/row, e.g. a Slider/ComboBox writing into a
      // worksheet cell) gets its selection from/to that cell via resetEmbeddedData()/
      // refreshVariable(), never from a variable-table parameter keyed by its own name --
      // refreshVariable() itself never puts such an assembly's value under its own name
      // (see the EmbeddedTableAssembly branch below). Applying a variable-table entry here
      // for this binding type can only be a stale/unrelated value (e.g. left over from
      // before the cell binding was configured, when the assembly was still unbound and
      // went through the generic fallback branch), so skip it. (#80020)
      if(!iassembly.isUnbound()) {
         Worksheet ws = getWorksheet();
         Assembly wsAssembly = ws == null ? null : ws.getAssembly(iassembly.getTableName());

         if(wsAssembly instanceof EmbeddedTableAssembly) {
            return;
         }
      }

      // refreshVariable() runs more than once for the same assembly in one init cycle
      // (inputDataChanged and resetAssembly both reach it), and after the first call the
      // variable table holds the value the assembly wrote itself. Only the table as it was
      // at the first lookup can hold a passed parameter, so mark the assembly here, before
      // the lookup, whether or not an entry is found. Otherwise the second call reads back
      // the assembly's own automatic value and fixes it as the selection (Bug #78081).
      // Use the absolute name as the dedup key so that same-named assemblies in parent and
      // embedded viewsheets are tracked independently.
      if(!parametersAppliedAssemblies.add(iassembly.getAbsoluteName())) {
         return;
      }

      VariableTable vt = wbox.getVariableTable();
      // Hyperlink parameters are keyed by the assembly's local name.
      String name = iassembly.getName();

      if(!vt.contains(name)) {
         // When the assembly is bound to a variable, passParams sends the parameter under
         // the variable name rather than the assembly name. Fall back to looking up the
         // variable that this assembly controls, using the same extraction logic as
         // refreshVariable().
         String tname = iassembly.getTableName();
         boolean isVarExtracted = iassembly.isVariable() && tname != null &&
            !tname.isEmpty() && tname.startsWith("$(");

         if(isVarExtracted) {
            tname = tname.substring(2, tname.length() - 1);
         }

         if(isVarExtracted && tname != null && !tname.isEmpty() && vt.contains(tname)) {
            name = tname;
         }
         else {
            return;
         }
      }

      Object val;

      try {
         val = vt.get(name);
      }
      catch(Exception e) {
         LOG.warn("Failed to look up hyperlink parameter for input assembly: " + name, e);
         return;
      }

      // Null parameter values are intentionally ignored to preserve design-time defaults;
      // a null entry in the variable table should not clear an existing default selection.
      // Note: VariableTable.put() also normalises empty and all-null Object[] arrays to null,
      // so this guard implicitly covers those cases as well.
      if(val == null) {
         return;
      }

      String dtype = iassembly.getDataType();

      try {
         if(iassembly instanceof SingleInputVSAssembly) {
            Object raw = val;

            if(raw instanceof Object[]) {
               Object[] arr = (Object[]) raw;
               raw = arr[0];
            }

            Object coerced = Tool.getData(dtype, raw);

            if(coerced != null) {
               // Return value is an output-reset hint; ignored here because the full
               // init cycle refreshes output after all assemblies are processed.
               ((SingleInputVSAssembly) iassembly).setSelectedObject(coerced);
            }
         }
         else if(iassembly instanceof CompositeInputVSAssembly) {
            Object[] arr = val instanceof Object[] ? (Object[]) val
               : new Object[] { val };
            List<Object> coerced = new ArrayList<>();

            for(Object item : arr) {
               Object c = Tool.getData(dtype, item);

               if(c != null) {
                  coerced.add(c);
               }
            }

            if(!coerced.isEmpty()) {
               // Return value is an output-reset hint; ignored here because the full
               // init cycle refreshes output after all assemblies are processed.
               ((CompositeInputVSAssembly) iassembly)
                  .setSelectedObjects(coerced.toArray());
            }
         }
      }
      catch(Exception e) {
         LOG.warn("Failed to coerce hyperlink parameter value for input assembly: " + name, e);
      }
   }

   private void applyComboBoxDateFormat(InputVSAssembly iassembly, VariableTable vt, String varName) {
      if(iassembly instanceof ComboBoxVSAssembly comboBox) {
         ComboBoxVSAssemblyInfo comboBoxInfo = (ComboBoxVSAssemblyInfo) comboBox.getVSAssemblyInfo();

         if(comboBoxInfo.isQueryDateFormat() && (XSchema.DATE.equals(comboBoxInfo.getDataType()) ||
            XSchema.TIME_INSTANT.equals(comboBoxInfo.getDataType()))) {
            vt.putFormat(varName, comboBoxInfo.getDateFormatPattern());
         }
         else {
            vt.removeFormat(varName);
         }
      }
   }

   private void removeInputProcessed(AssemblyEntry assemblyEntry, ChangedAssemblyList clist) {
      if(assemblyEntry != null) {
         AssemblyEntry fullEntry = new AssemblyEntry(
            this.entry.getPath() + "/" + assemblyEntry.getAbsoluteName(), assemblyEntry.getType());

         if(clist != null && clist.isInputChangeProcessed(fullEntry)) {
            clist.removeInputChangeProcessed(fullEntry);
            AssemblyRef[] refs = vs.getDependings(assemblyEntry);

            if(refs == null) {
               return;
            }

            for(AssemblyRef ref : refs) {
               removeInputProcessed(ref.getEntry(), clist);
            }
         }
      }
   }

   /**
    * Process the changed selections, until the selection list is empty.
    *
    * @param entry      the specified assembly entry to process, or null to
    *                   process entries in the clist selection list.
    * @param clist      the specified changed assembly list.
    * @param rselection <tt>true</tt> reset selection, <tt>false</tt> otherwise
    * @param initing    <tt>true</tt> if initing the viewsheet.
    */
   private void processSelections(AssemblyEntry entry,
                                  ChangedAssemblyList clist,
                                  boolean rselection,
                                  boolean initing,
                                  Set<String> scopied)
      throws Exception
   {
      if(disposed) {
         return;
      }

      List<AssemblyEntry> list = clist.getSelectionList();

      if(list.isEmpty()) {
         return;
      }

      Tool.mergeSort(list, new SelectionComparator(vs, scopied));
      Assembly assembly = entry == null ? null : vs.getAssembly(entry);

      if(!(assembly instanceof SelectionVSAssembly)) {
         entry = list.get(0);
         assembly = vs.getAssembly(entry);
      }

      // @by: ChrisSpagnoli bug1412261632374 #3 2014-10-16
      // It is possible for client to send VSLayoutEvent with an assembly
      // which has since been deleted.  So, check for null before proceeding.
      if(assembly == null) {
         return;
      }

      processSelection((SelectionVSAssembly) assembly, entry, clist, rselection, initing, scopied);

      // as the selection set might vary in the process,
      // we have to call the method recursively
      clist.removeFromSelectionList(entry); // avoid infinite loop
      processSelections(null, clist, rselection, initing, scopied);
   }

   /**
    * Refresh the runtime condition list.
    * @return the selection assemblies.
    */
   protected List<SelectionVSAssembly> refreshRuntimeConditionList(String table, boolean ignore,
                                                                   Set<String> processed)
      throws Exception
   {
      final List<SelectionVSAssembly> dependedSelections =
         Arrays.asList(getSelectionVSAssemblies(table));

      if(ignore || processed.contains(table)) {
         return dependedSelections;
      }

      Worksheet ws = getWorksheet();
      Assembly assembly0 = ws.getAssembly(table);

      if(!(assembly0 instanceof AbstractTableAssembly)) {
         return dependedSelections;
      }

      AbstractTableAssembly tassembly = (AbstractTableAssembly) assembly0;
      ConditionList conds;
      SourceInfo sourceInfo = tassembly.getSourceInfo();
      String source = sourceInfo == null ? null : sourceInfo.getSource();
      DataSourceRegistry registry = DataSourceRegistry.getRegistry();
      XDataSource ds = null;

      if(source != null) {
         ds = registry.getDataSource(source);

         if(ds == null && sourceInfo.getPrefix() != null) {
            ds = registry.getDataSource(sourceInfo.getPrefix());
         }
      }

      // since model cube finally will execute by jdbc query, so use normal way to merge condition
      // to make sure rangeslider can generate right condition like "greater than min and less
      // than max" which min and max are specific data type insteadof generating one of condition
      // with selected string values for cube which may not match the column type in db.
      if(tassembly instanceof CubeTableAssembly && !(ds instanceof JDBCDataSource)) {
         conds = getMergedCubeConditionList(dependedSelections);
      }
      else {
         conds = getMergedConditionList(dependedSelections,
                                        !(tassembly instanceof CubeTableAssembly),
                                        UnaryOperator.identity());
      }

      MVSession session = getAssetQuerySandbox().getMVSession();

      if(tassembly != null) {
         setRuntimeConditionList(ws, tassembly, table, conds, session);
      }

      if(dependedSelections.size() != 0) {
         SelectionVSAssembly selectionVSAssembly = dependedSelections.get(0);

         if(!isRootVSAssembly(selectionVSAssembly)) {
            Assembly[] dependedAssemblies =
               AssetUtil.getDependedAssemblies(vs, selectionVSAssembly, false, false, true);
            processed.add(table);

            for(Assembly assembly : dependedAssemblies) {
               if(assembly instanceof VSAssembly) {
                  String tableName = ((VSAssembly) assembly).getTableName();

                  if(tableName != null) {
                     refreshRuntimeConditionList(((VSAssembly) assembly).getTableName(), ignore,
                                                 processed);
                  }
               }
            }
         }
      }

      return dependedSelections;
   }

   /**
    * Apply the merged condition list of the selections to a worksheet table.
    * @param ws the worksheet of the table.
    * @param tassembly the table.
    * @param table the name of the table.
    * @param conds the merged condition list.
    * @param session the mv session.
    */
   void setRuntimeConditionList(Worksheet ws, AbstractTableAssembly tassembly, String table,
                                ConditionList conds, MVSession session)
   {
      // the worksheet table is shared by the queries of all the requests on the viewsheet,
      // which fetch their data without the sandbox lock (74001) and copy it under the
      // worksheet lock (VSAQuery.getVSTableAssembly, 77867), so change it under that lock
      synchronized(ws) {
         // mark table as having selection. used by jdbc pushdown for caching
         tassembly.setProperty("vs.selection.bound", "true");

         // condition might require calc column
         if(conds != null) {
            addConditionCalcToColumn(tassembly, table, conds);
         }

         if(session != null) {
            session.clearInitialized(tassembly.getName());
         }

         // if is a crosstab or a rotated table, the condition list has to be
         // post processed, otherwise we should check if aggregate info exists.
         // isPlain() only reflects the crosstab UI flag, so also check for a
         // non-empty AggregateInfo (e.g. a chart-bound table with group/aggregate
         // columns) to avoid pushing a condition on an aggregated column into the
         // SQL WHERE clause, which produces an invalid non-aggregate SELECT column.
         boolean post = !tassembly.isPlain() || !tassembly.getAggregateInfo().isEmpty();
         ColumnSelection columns = tassembly.getColumnSelection(post);
         conds = VSUtil.normalizeConditionList(columns, conds);

         if(post) {
            tassembly.setPostRuntimeConditionList(conds);
         }
         else {
            tassembly.setPreRuntimeConditionList(conds);

            // @by stephenwebster, For Bug #277
            // When updating the pre runtime conditions we should also check
            // to see if the worksheet assembly is being referenced in another
            // assembly's conditions as a subquery.  If so, the pre runtime
            // conditions should be updated for it as well.  I don't see a
            // usage for post runtime conditions, so I only applied the logic
            // here.
            for(Assembly assembly : ws.getAssemblies()) {
               if(assembly instanceof TableAssembly) {
                  ConditionListWrapper cWrapper = ((TableAssembly) assembly).getPreConditionList();

                  if(cWrapper == null) {
                     continue;
                  }

                  ConditionList condList = cWrapper.getConditionList();

                  for(int i = 0; i < condList.getSize(); i += 2) {
                     ConditionItem item = condList.getConditionItem(i);
                     XCondition xcond = item.getXCondition();

                     if(!(xcond instanceof AssetCondition)) {
                        continue;
                     }

                     AssetCondition cond = (AssetCondition) xcond;
                     SubQueryValue sub = cond.getSubQueryValue();

                     if(sub == null) {
                        continue;
                     }

                     String subTable = sub.getTable().getName();

                     if(subTable.equals(table)) {
                        sub.getTable().setPreRuntimeConditionList(conds);
                     }
                  }
               }
            }
         }
      }
   }

   private ConditionList getMergedCubeConditionList0(DataRef column, List<Object> values) {
      ConditionList conds = new ConditionList();
      Condition cond = new Condition();
      cond.setOperation(Condition.ONE_OF);
      cond.setValues(values);
      ConditionItem conditionItem = new ConditionItem();
      conditionItem.setLevel(0);
      conditionItem.setXCondition(cond);
      conditionItem.setAttribute(column);
      conds.append(conditionItem);

      return conds;
   }

   private ConditionList getMergedCubeConditionList(List<SelectionVSAssembly> selectionAssemblies)
      throws Exception
   {
      final List<ConditionList> conditionLists = new ArrayList<>();

      for(SelectionVSAssembly sassembly : selectionAssemblies) {
         updateAssembly(sassembly, true);

         ConditionList conditionList = sassembly.getConditionList();
         List<Object> selectVals = new ArrayList<>();

         if(sassembly instanceof TimeSliderVSAssembly) {
            TimeSliderVSAssemblyInfo assemblyInfo =
               (TimeSliderVSAssemblyInfo) sassembly.getVSAssemblyInfo();
            SelectionList slist = assemblyInfo.getSelectionList();
            TimeSliderVSAssembly timeSliderVSAssembly = (TimeSliderVSAssembly) sassembly;
            TimeInfo timeInfo = timeSliderVSAssembly.getTimeInfo();

            if(timeInfo instanceof SingleTimeInfo) {
               if(slist != null) {
                  for(int i = 0; i < slist.getSelectionValueCount(); i++) {
                     SelectionValue sval = slist.getSelectionValue(i);

                     if(sval.isSelected()) {
                        selectVals.add(sval.getValue());
                     }
                  }
               }

               if(conditionList != null) {
                  ConditionList conds = getMergedCubeConditionList0(
                     conditionList.getConditionItem(0).getAttribute(), selectVals);
                  conditionLists.add(conds);
               }
            }
            else {
               DataRef[] dataRefs = ((CompositeTimeInfo) timeInfo).getDataRefs();
               List<Object>[] refSelectedValues = new List[dataRefs.length];

               if(slist != null) {
                  for(int i = 0; i < slist.getSelectionValueCount(); i++) {
                     SelectionValue sval = slist.getSelectionValue(i);

                     if(!sval.isSelected() || sval == null) {
                        continue;
                     }

                     String[] values = sval.getValue().split("::");

                     if(values.length != dataRefs.length) {
                        break;
                     }

                     for(int j = 0; j < values.length; j++) {
                        List<Object> objects = refSelectedValues[j];

                        if(objects == null) {
                           objects = new ArrayList<>();
                           refSelectedValues[j] = objects;
                        }

                        objects.add(values[j]);
                     }
                  }

                  for(int i = 0; i < dataRefs.length; i++) {
                     if(refSelectedValues[i] != null) {
                        conditionLists.add(getMergedCubeConditionList0(dataRefs[i], refSelectedValues[i]));
                     }
                  }
               }
            }
         }
         else {
            conditionLists.add(conditionList);
         }
      }

      return VSUtil.mergeConditionList(conditionLists, JunctionOperator.AND);
   }

   /**
    * @param memoryRange true to evaluate the string range of a composite range slider in
    *                    memory (non-cube tables), see {@link #markMemoryOnly}.
    * @param selection gets the selection to use for one, null to leave it out. It is called after
    *                  the update of the selection.
    */
   ConditionList getMergedConditionList(List<SelectionVSAssembly> selectionAssemblies,
                                        boolean memoryRange,
                                        UnaryOperator<SelectionVSAssembly> selection)
      throws Exception
   {
      final List<ConditionList> conditionLists = new ArrayList<>();

      for(SelectionVSAssembly sassembly : selectionAssemblies) {
         updateAssembly(sassembly, true);
         SelectionVSAssembly used = selection.apply(sassembly);

         if(used == null) {
            continue;
         }

         ConditionList conds = used.getConditionList();

         if(memoryRange) {
            conds = markMemoryOnly(used, conds);
         }

         conditionLists.add(conds);
      }

      return VSUtil.mergeConditionList(conditionLists, JunctionOperator.AND);
   }

   /**
    * Bug #82975, the ticks of a composite range slider are sorted in java
    * (TimeSliderVSAQuery.sortNullFirst, string.compare.casesensitive) while the range
    * condition built from them compares strings with the collation of the database when it
    * is merged into the sql, which selects rows other than the ticks between the selected
    * ends. Mark the condition so that it is evaluated in memory with the tick comparator.
    * Other selections (single time info, numeric/date composite) keep being pushed down.
    */
   static ConditionList markMemoryOnly(SelectionVSAssembly sassembly, ConditionList conds) {
      if(conds == null || !(sassembly instanceof TimeSliderVSAssembly)) {
         return conds;
      }

      TimeInfo tinfo = ((TimeSliderVSAssembly) sassembly).getTimeInfo();

      if(!(tinfo instanceof CompositeTimeInfo) ||
         Arrays.stream(((CompositeTimeInfo) tinfo).getDataRefs())
            .noneMatch(ref -> ref != null && XSchema.STRING.equals(ref.getDataType())))
      {
         return conds;
      }

      conds = conds.clone();

      for(int i = 0; i < conds.getSize(); i += 2) {
         XCondition xcond = conds.getConditionItem(i).getXCondition();

         if(xcond instanceof Condition) {
            ((Condition) xcond).setMemoryOnly(true);
         }
      }

      return conds;
   }

   /**
    * Add the condition used calc ref to table column selection.
    * @param assembly table assembly.
    * @param table the vsassembly bind table name.
    */
   private void addConditionCalcToColumn(TableAssembly assembly, String table,
                                         ConditionList conds)
   {
      ColumnSelection calcs = new ColumnSelection();
      VSUtil.appendCalcFields(calcs, table, vs, true);
      boolean changed = false;
      ColumnSelection columns = assembly.getColumnSelection();

      for(int i = 0; i < conds.getSize(); i += 2) {
         ConditionItem citem = conds.getConditionItem(i);
         DataRef cref = citem.getAttribute();

         if(cref == null) {
            continue;
         }

         DataRef ref = calcs.getAttribute(cref.getName());

         if(ref != null) {
            columns.addAttribute(ref);
            changed = true;
         }
      }

      if(changed) {
         assembly.resetColumnSelection();
      }
   }

   /**
    * Process selection change.
    *
    * @param assembly   the specified selection viewsheet assembly.
    * @param clist      the specified changed assembly list.
    * @param rselection <tt>true</tt> to reset selection, <tt>false</tt> otherwise.
    * @param initing    <tt>true</tt> if initing the viewsheet.
    */
   private void processSelection(SelectionVSAssembly assembly, AssemblyEntry entry0,
                                 ChangedAssemblyList clist, boolean rselection,
                                 boolean initing, Set<String> scopied)
      throws Exception
   {
      try {
         if(disposed) {
            return;
         }

         AssemblyEntry aentry = assembly.getAssemblyEntry();
         clist.addProcessedTimes(aentry);
         int scount = clist.getProcessedTimes(aentry);

         // @by billh, this is to avoid infinite loop in selecion.
         // For example, S1 and S2 bind to the same table, but S1 depends on
         // S2 in availability (S1.enabled = S2.selectedObjects.length > 0)
         if(scount > 2 && (!clist.isBreakable() || clist.getProcessedList().contains(aentry))) {
            clist.removeFromSelectionList(aentry);
            return;
         }

         if(wbox == null) {
            clist.removeFromSelectionList(aentry);

            if(assembly instanceof AssociatedSelectionVSAssembly) {
               AssociatedSelectionVSAssembly asassembly =
                  (AssociatedSelectionVSAssembly) assembly;
               asassembly.setSelectionList(null);
               asassembly.setStateSelectionList(null);
            }

            return;
         }

         String table = assembly.getTableName();
         List<String> tables = assembly.getTableNames();
         updateAssembly(assembly, true);

         // not yet bound?
         if(table == null || table.length() == 0) {
            clist.removeFromSelectionList(aentry);

            if(assembly instanceof AssociatedSelectionVSAssembly) {
               AssociatedSelectionVSAssembly asassembly =
                  (AssociatedSelectionVSAssembly) assembly;
               asassembly.setSelectionList(null);
               asassembly.setStateSelectionList(null);
            }

            if(assembly instanceof TimeSliderVSAssembly) {
               TimeSliderVSAssembly asassembly = (TimeSliderVSAssembly) assembly;
               asassembly.setSelectionList(null);
               asassembly.setStateSelectionList(null);
            }

         // @by nickgao,this will lead to the not selected dates,and
         // ArrayIndexOutofBoundsException when export a calendar.
         /*
            if(assembly instanceof CalendarVSAssembly) {
               CalendarVSAssembly asassembly =
                  (CalendarVSAssembly) assembly;
               asassembly.setDates(new String[0]);
               asassembly.setRange(new String[0]);
            }
         */

            if(!initing) {
               processSharedFilters(assembly, clist, false);
            }

            return;
         }

         // worksheet
         Worksheet ws = getWorksheet();
         boolean vsAssemblySource = false;

         if(assembly instanceof AbstractSelectionVSAssembly) {
            vsAssemblySource = ((AbstractSelectionVSAssembly) assembly).getSourceType() ==
               XSourceInfo.VS_ASSEMBLY;
         }

         AbstractTableAssembly tassembly = vsAssemblySource ? null :
            (AbstractTableAssembly) ws.getAssembly(table);

         if(tassembly == null && !vsAssemblySource) {
            clist.removeFromSelectionList(aentry);

            if(assembly instanceof AssociatedSelectionVSAssembly) {
               AssociatedSelectionVSAssembly asassembly = (AssociatedSelectionVSAssembly) assembly;
               asassembly.setSelectionList(null);
               asassembly.setStateSelectionList(null);
            }

            if(!initing) {
               processSharedFilters(assembly, clist, false);
            }

            return;
         }

         AssociatedSelectionVSAssembly associated =
            assembly instanceof AssociatedSelectionVSAssembly ?
               (AssociatedSelectionVSAssembly) assembly : null;

         final SelectionVSAssembly[] selectionAssemblies;


         if(tables != null) {
            selectionAssemblies = tables.stream().filter(t -> t != null)
               .map(t -> getSelectionVSAssemblies(t))
               .filter(ts -> ts != null)
               .flatMap(Arrays::stream)
               .distinct()
               .toArray(SelectionVSAssembly[]::new);
         }
         else {
            selectionAssemblies = getSelectionVSAssemblies(table);
         }

         // Iterate over SelectionVSAssemblies that share the same table binding
         // as the processed assembly, and refresh their selection value.
         // Note: Non AssociatedSelectionVSAssembly processing is deferred.
         for(SelectionVSAssembly sassembly : selectionAssemblies) {
            if(sassembly instanceof TimeSliderVSAssembly &&
               clist.getSelectionList().contains(sassembly.getAssemblyEntry()))
            {
               TimeSliderVSAssembly tsassembly = (TimeSliderVSAssembly) sassembly;

               try {
                  TimeSliderVSAQuery query = (TimeSliderVSAQuery) VSAQuery.
                     createVSAQuery(this, sassembly, DataMap.NORMAL);
                  Object obj = getData(sassembly.getName());
                  query.refreshSelectionValue(obj);
               }
               catch(ConfirmException | CancelledException ex) {
                  throw ex;
               }
               catch(Exception ex) {
                  // The column this slider is bound to (e.g. a chart measure, if this
                  // slider is a filter on a chart) may have just been removed from its
                  // source by the change that triggered this refresh. Don't let one
                  // stale binding fail refreshing every other selection on the sheet;
                  // just leave this slider showing no selection until it is rebound
                  // or removed.
                  LOG.warn("Failed to refresh selection value for: {}",
                     sassembly.getAbsoluteName(), ex);
                  tsassembly.setSelectionList(null);
                  tsassembly.setStateSelectionList(null);
               }
            }

            if(sassembly instanceof CalendarVSAssembly &&
               clist.getSelectionList().contains(sassembly.getAssemblyEntry()))
            {
               CalendarVSAQuery query = (CalendarVSAQuery) VSAQuery.
                  createVSAQuery(this, sassembly, DataMap.NORMAL);
               Object obj = getData(sassembly.getName());
               query.refreshSelectionValue(obj);
            }

            if(associated == null && sassembly instanceof AssociatedSelectionVSAssembly) {
               associated = (AssociatedSelectionVSAssembly) sassembly;
            }
         }

         // Process the AssociatedSelectionVSAssemblies (like Selection List
         // and Trees) that are based on the same table binding.
         if(associated != null) {
            processAssociation(associated, clist, initing, scopied);
         }
         // if not associated selection, we still need to process viewchange
         // so CurrentSelection container is updated
         else if(entry0 != null) {
            viewChanged(entry0, clist, rselection, initing, true);
         }

         // @by davidd, Shared filters are already processed when opening a vs
         if(!initing) {
            // @davidd bug1364406849572, Process local shared filters
            SelectionVSAssembly[] sarr = getSelectionVSAssemblies(table);

            // Process the assembly filters first
            processSharedFilters(assembly, clist, false);

            // Process other affected assembly filters
            for(SelectionVSAssembly selectionVSAssembly : sarr) {
               if(selectionVSAssembly != assembly) {
                  processSharedFilters(selectionVSAssembly, clist, false);
               }
            }
         }

         final Set<SelectionVSAssembly> selections =
            applySelectionConditions(getDependentTableNames(assembly));

         selections.forEach((s) -> clist.getSelectionList().remove(s.getAssemblyEntry()));

         // perform output changed
         for(SelectionVSAssembly sassembly : selections) {
            if(sassembly != null) {
               AssemblyEntry entry = sassembly.getAssemblyEntry();
               AssemblyRef[] refs = sassembly.getViewsheet().getOutputDependings(entry);

               for(AssemblyRef ref : refs) {
                  if(ref.getType() == AssemblyRef.INPUT_DATA) {
                     inputDataChanged(ref.getEntry(), clist, rselection, initing, true);
                  }
                  else if(ref.getType() == AssemblyRef.OUTPUT_DATA &&
                     !ref.getEntry().equals(entry))
                  {
                     outputDataChanged(ref.getEntry(), clist, rselection, initing);
                  }
                  else if(ref.getType() == AssemblyRef.VIEW) {
                     viewChanged(ref.getEntry(), clist, rselection, initing, true);
                  }
               }
            }
         }
      }
      catch(ConfirmDataException ex) {
         if(assembly != null) {
            ex.setName(assembly.getAbsoluteName());
         }

         throw ex;
      }
   }

   /**
    * Get the worksheet tables whose runtime conditions depend on the selection.
    */
   private Set<String> getDependentTableNames(SelectionVSAssembly assembly) {
      if(isUnsupportedSelection(assembly)) {
         return new HashSet<>();
      }
      else if(assembly instanceof AssociatedSelectionVSAssembly) {
         final SelectionVSAssembly[] sarr =
            SelectionVSUtil.getRelatedSelectionAssemblies((AssociatedSelectionVSAssembly) assembly)
               .toArray(new SelectionVSAssembly[0]);
         return Arrays.stream(sarr)
            .flatMap((s) -> s.getTableNames().stream())
            .collect(Collectors.toSet());
      }

      return new HashSet<>(assembly.getTableNames());
   }

   /**
    * Install the current state of the selections as runtime conditions on the tables.
    * @return the selection assemblies sharing those tables.
    */
   private Set<SelectionVSAssembly> applySelectionConditions(Set<String> tables)
      throws Exception
   {
      final Set<SelectionVSAssembly> selections = new HashSet<>();

      for(String tname : tables) {
         selections.addAll(refreshRuntimeConditionList(tname, false, new HashSet<>()));
      }

      return selections;
   }

   private boolean isUnsupportedSelection(VSAssembly assembly) {
      return WizardRecommenderUtil.isWizardTempAssembly(assembly.getAbsoluteName())
         || assembly.isWizardEditing();
   }

   /**
    * Execute the view of an assembly.
    * @param name the name of the specified assembly.
    * @param force <tt>true</tt> to execute the view forcely, <tt>false</tt>
    * otherwise.
    */
   public void executeView(String name, boolean force) throws Exception {
      executeView(name, force, false);
   }

   /**
    * Execute the view of an assembly.
    * @param name the name of the specified assembly.
    * @param force <tt>true</tt> to execute the view forcely, <tt>false</tt>
    * otherwise.
    * @param initing <tt>true</tt> if initing the viewsheet.
    */
   public void executeView(String name, boolean force, boolean initing) throws Exception {
      executeView(name, force, initing, true);
   }

   /**
    * Execute the view of a KPI card whose read was cancelled, so that its pieces show missing
    * numbers. It doesn't read the data again.
    */
   public void executeCancelledCardView(String name) throws Exception {
      executeView(name, true, false, false);
   }

   private void executeView(String name, boolean force, boolean initing, boolean readCard)
      throws Exception
   {
      int index = name.lastIndexOf('.');

      if(index >= 0) {
         ViewsheetSandbox box = getSandbox(name.substring(0, index));

         if(box == null) {
            return;
         }

         name = name.substring(index + 1);
         box.executeView(name, false, initing, readCard);
         return;
      }

      if(disposed) {
         return;
      }

      VSAssembly assembly = vs.getAssembly(name);

      if(assembly == null || !force && vset.contains(name)) {
         return;
      }

      // a script of the card's data reads the card, its view has to wait for the data
      if(isCard(assembly) && isReadingCard(assembly)) {
         return;
      }

      // left unmarked, so that the newer request that reads the data runs the view
      if(readCard && isCard(assembly)) {
         try {
            if(!readCardData(name)) {
               return;
            }
         }
         catch(CancelledException ex) {
            if(disposed) {
               throw ex;
            }

            // the pieces show missing numbers, and the other views go on as beside a text
            LOG.debug("The data of the card {} was cancelled", name, ex);
         }
      }

      try {
         if(Thread.currentThread() instanceof GroupedThread) {
           ((GroupedThread) Thread.currentThread())
               .addRecord(LogContext.ASSEMBLY, assembly.getAbsoluteName());
         }

         VSAssemblyInfo info = assembly.getVSAssemblyInfo();
         RichTitleAssemblyInfo titleHost = RichTitleAssemblyInfo.of(assembly);

         // if executing view, the dynamic values of the assembly will be re-executed.
         // however, if the value of a dynamic proeprty is set in script, it would not
         // be cleared and the previous value will be kept. we explicitly clear the
         // dynamic values in this narrow case. (43202, 43235)
         if(info.getScript() != null && !info.getScript().isEmpty() && info.isScriptEnabled()) {
            List<DynamicValue> cleared = info.getViewDynamicValues(true);

            // they ran with the data, not with the view
            if(isCard(assembly)) {
               cleared = exclude(cleared, getCardDataValues(assembly));
            }

            cleared.stream()
               // only clear dynamic values so values set in assembly script won't get lost(43202).
               .filter(v -> VSUtil.isDynamic(v))
               .forEach(v -> v.setRValue(null));
         }
         // nothing left to replace what the last script wrote to the title
         else if(titleHost != null && titleHost.getRichTitle() != null) {
            titleHost.getRichTitle().clearScript();
         }

         // view might depend on the dynamic values from data
         List<DynamicValue> dvalues = excludeFooter(assembly, assembly.getDynamicValues());

         if(assembly instanceof ChartVSAssembly chart &&
            DateComparisonExpressions.uses(chart.getChartInfo().getRichTitle()))
         {
            List<DynamicValue> titleValues = chart.getChartInfo().getTitleDynamicValues();
            executeDynamicValues(name, exclude(dvalues, titleValues));
            applyDateComparison(chart);
            executeDynamicValues(name, titleValues);
         }
         else {
            executeDynamicValues(name, dvalues);
         }

         ScriptException titleFailure = runViewDynamicValues(name, assembly);

         if(titleFailure != null) {
            // costs the assembly neither its links nor its script
            recordViewFailure(titleFailure);
         }

         if(titleHost != null) {
            // a title of the view values is matched with them
            if(titleHost.isTitleEvaluatedWithData()) {
               matchRichTitle(assembly, getRichTitle(assembly));
            }

            updateRichTitlePresence(assembly, getRichTitle(assembly));
         }

         executeFooter(assembly, true);
         List<DynamicValue> hvalues = assembly.getHyperlinkDynamicValues();

         try{
            executeDynamicValues(name, hvalues, () -> "");
         }
         catch(Exception e) {
            Tool.addUserMessage(Catalog.getCatalog().getString(
                                   "viewer.viewsheet.hyperlinkScriptFailed", e.getMessage()));
         }

         // try refreshing metadata, for the other vsassemblies might use it
         // in script, e.g. Text1.text = Chart1['xFields'][0]
         refreshMetaData(assembly);

         if(assembly instanceof SelectionVSAssembly) {
            VSAQuery query = VSAQuery.createVSAQuery(this, assembly, DataMap.NORMAL);

            // @by billh, fix customer bug bug1307047842800
            // execute script in time slider to apply changes
            ((SelectionVSAQuery) query).refreshViewSelectionValue();

            if(assembly instanceof TimeSliderVSAssembly &&
               ((TimeSliderVSAssembly) assembly).getTimeInfo() instanceof SingleTimeInfo)
            {
               TimeSliderVSAQuery tquery = (TimeSliderVSAQuery) query;
               tquery.refreshSelectionValue(tquery.getData());
            }
         }
         else if(assembly instanceof ListInputVSAssembly) {
            if(initing && !((ListInputVSAssemblyInfo) assembly.getVSAssemblyInfo()).isForm()) {
               dmap.removeAll(name);
            }

            Object data = getData(name);
            ListInputVSAssembly lassembly = (ListInputVSAssembly) assembly;

            if(data instanceof ListData) {
               VSAQuery query = VSAQuery.createVSAQuery(this, lassembly, DataMap.NORMAL);
               executeScript(assembly);
               // a checkpoint has no runtime list data; the cached data is what the query
               // would set as the runtime list data again (Bug #82546)
               if(lassembly.getRListData() == null) {
                  lassembly.setRListData((ListData) data);
               }

               ListData ldata = (ListData) lassembly.getRListData().clone();
               ((InputVSAQuery) query).refreshView(ldata);
               Object[] values = ldata.getValues();
               lassembly.setLabels(ldata.getLabels());
               lassembly.setValues(values);
               lassembly.setFormats(ldata.getFormats());

               boolean openVS = Boolean.TRUE.equals(VSUtil.OPEN_VIEWSHEET.get());
               VSAssemblyInfo vsAssemblyInfo = lassembly.getVSAssemblyInfo();

               if(vsAssemblyInfo instanceof CheckBoxVSAssemblyInfo && openVS &&
                  ((CheckBoxVSAssemblyInfo) vsAssemblyInfo).isSelectFirstItem() &&
                  values != null && values.length > 0 &&
                  (((CheckBoxVSAssemblyInfo) vsAssemblyInfo).getSelectedObjects() == null ||
                  ((CheckBoxVSAssemblyInfo) vsAssemblyInfo).getSelectedObjects().length == 0))
               {
                  ((CheckBoxVSAssemblyInfo) vsAssemblyInfo)
                     .setSelectedObjects(new Object[] {values[0]});
                  applyShareFilter(lassembly);
               }

               lassembly.validate();

               refreshVariable(lassembly, initing);
            }
         }
         // by yanie: bug1412619712845
         // first execute script, then updateHighlight, otherwise, if the value
         // is set via script, the highlight will be behind another refresh
         //else if(assembly instanceof OutputVSAssembly) {
         //   OutputVSAssembly oassembly = (OutputVSAssembly) assembly;
         //   oassembly.updateHighlight(getAllVariables(),
         //      getConditionAssetQuerySandbox(assembly.getViewsheet()));
         //}
         else if(assembly.getAssemblyType() == Viewsheet.CURRENTSELECTION_ASSET) {
            ((CurrentSelectionVSAssembly) assembly).updateOutSelection();
         }
         else if(assembly instanceof ChartVSAssembly) {
            ChartVSAssembly chart = (ChartVSAssembly) assembly;
            Dimension size = VSUtil.getContentSize(chart, null);
            ChartDescriptor cdesc = chart.getChartDescriptor();

            // @davidd bug1364406849572, To prevent clearing an already
            // processed chart, moved clearGraph from addAssemblyEntries to here
            // avoid wiping out dynamic values when VGraphPair created repeatedly
            clearGraphIfChanged(name, cdesc);
            LegendsDescriptor ldesc = cdesc == null ? null : cdesc.getLegendsDescriptor();
            GraphUtil.fixLegendsRatio(chart.getVSChartInfo(), ldesc, size.width, size.height);
            GraphUtil.fixChartForeground(chart.getChartInfo());
         }
         else if(assembly instanceof TableVSAssembly) {
            TableVSAssemblyInfo tinfo = (TableVSAssemblyInfo) assembly.getVSAssemblyInfo();

            // execute data for ComboboxColumnOption
            if(isRuntime() && tinfo.isForm()) {
               ColumnSelection columns = tinfo.getColumnSelection();

               for(int i = 0; i < columns.getAttributeCount(); i++) {
                  DataRef ref = columns.getAttribute(i);

                  if(!(ref instanceof FormRef) || !(((FormRef) ref).getOption()
                     instanceof ComboBoxColumnOption))
                  {
                     continue;
                  }

                  ComboBoxColumnOption option =
                     (ComboBoxColumnOption) ((FormRef) ref).getOption();
                  ListData data = (ListData) getData(name + "^" + i + "^" + FORM_OPTION);
                  option.setListData(data);
              }
            }
         }

         boolean titleScripted = isTitleScripted(assembly);
         executeScript(assembly);

         // a script may have changed which runs read their series' presence
         if(titleScripted || isTitleScripted(assembly)) {
            updateRichTitlePresence(assembly, getRichTitle(assembly));
         }

         // reposition input child in bottom-tab container after script may
         // have changed label properties (visible, position, gap, font).
         // a position explicitly set by script is kept as is (Bug #77369)
         if(assembly instanceof InputVSAssembly &&
            !assembly.getVSAssemblyInfo().isPositionByScript() &&
            assembly.getContainer() instanceof TabVSAssembly tabContainer)
         {
            TabVSAssemblyInfo tabInfo =
               (TabVSAssemblyInfo) tabContainer.getVSAssemblyInfo();

            if(tabInfo.isBottomTabs()) {
               TabVSAssemblyInfo.repositionChildForBottomTabs(
                  tabInfo, assembly.getVSAssemblyInfo(), assembly.getPixelSize());
            }
         }

         // by yanie: bug1412619712845
         // updateHighlight after script execution to make sure the value set
         // via script can be used in highlight in time.
         if(assembly instanceof OutputVSAssembly) {
            OutputVSAssembly oassembly = (OutputVSAssembly) assembly;
            oassembly.updateHighlight(getAllVariables(),
               getConditionAssetQuerySandbox(assembly.getViewsheet()));
         }
      }
      catch(ScriptException e) {
         recordViewFailure(e);
      }
      finally {
         // after a cancelled read the view of the newer numbers is to come
         if(!isCard(assembly) || dmap.get(name, DataMap.CARD) != null) {
            vset.add(name);
         }
         else {
            vset.remove(name);
         }
      }
   }

   private static void recordViewFailure(ScriptException failure) {
      List<Exception> exs = WorksheetService.ASSET_EXCEPTIONS.get();

      if(exs != null) {
         exs.add(failure);
      }
      else {
         exs = new ArrayList<>();
         exs.add(failure);
         WorksheetService.ASSET_EXCEPTIONS.set(exs);
      }
   }

   private void applyShareFilter(VSAssembly assembly) {
      // Resolve filterId on the source node while getViewsheet() is available.
      // VSAssemblyInfo.vs is transient and returns null on remote cluster nodes.
      final String filterId = getViewsheet().getViewsheetInfo().getFilterID(assembly.getName());

      if(filterId == null) {
         return;
      }

      ViewsheetService engine = ViewsheetEngine.getViewsheetEngine();

      if(!engine.hasAtLeastRuntimeViewsheets(getUser(), 2)) {
         return;
      }

            // Use identity hash to identify the source viewsheet and skip it in the task.
      // A runtime ID lookup is not safe here because applyShareFilter is called during
      // viewsheet open (openVS=true) before the RuntimeViewsheet may be registered in
      // the cache. identityHashCode collisions are theoretically possible but extremely
      // rare; on remote nodes the source viewsheet is never present so no skip is needed.
      final int viewsheetIdentity = System.identityHashCode(getViewsheet());
      final Principal user = getUser();

      // Fire-and-forget — invokeOnAll may block up to 5 minutes waiting on remote nodes
      // and must not block sandbox execution.
      CompletableFuture.runAsync(
         () -> engine.invokeOnAll(new ApplyShareFilterTask(assembly, filterId, viewsheetIdentity, user)),
         SharedFilterService.SHARED_FILTER_EXECUTOR);
   }

   private static final class ApplyShareFilterTask implements ViewsheetService.Task<String> {
      public ApplyShareFilterTask(VSAssembly assembly, String filterId,
                                  int viewsheetIdentity, Principal user)
      {
         this.assembly = assembly;
         this.filterId = filterId;
         this.viewsheetIdentity = viewsheetIdentity;
         this.user = user;
      }

      @Override
      public String apply(ViewsheetService service) throws Exception {
         RuntimeViewsheet[] arr = service.getRuntimeViewsheets(user);

         for(RuntimeViewsheet rvs : arr) {
            if(rvs == null || System.identityHashCode(rvs.getViewsheet()) == viewsheetIdentity) {
               continue;
            }

            Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();

            if(box.isPresent()) {
               box.get().processSharedFilters(assembly, filterId, null, true);
            }
         }

         return null;
      }

      private final VSAssembly assembly;
      private final String filterId;
      private final int viewsheetIdentity;
      private final Principal user;
   }

   /**
    * Reset view.
    * @param name the specified name.
    */
   private void resetView(String name) {
      int index = name.lastIndexOf('.');

      if(index >= 0) {
         ViewsheetSandbox box = getSandbox(name.substring(0, index));

         if(box == null) {
            return;
         }

         name = name.substring(index + 1);
         box.resetView(name);
         return;
      }

      vset.remove(name);
   }

   /**
    * Get the viewsheet table lens.
    * @param name the specified table data assembly name.
    * @param detail <tt>true</tt> if show detail, <tt>false</tt> otherwise.
    * @return the viewsheet table lens.
    */
   public VSTableLens getVSTableLens(String name, boolean detail) throws Exception {
      return getVSTableLens(name, detail, Float.NaN);
   }

   /**
    * Get the viewsheet table lens.
    * @param name the specified table data assembly name.
    * @param detail <tt>true</tt> if show detail, <tt>false</tt> otherwise.
    * @return the viewsheet table lens.
    */
   public VSTableLens getVSTableLens(String name, boolean detail, float rscaleFont)
         throws Exception
   {
      return getVSTableLens(name, detail, rscaleFont, false);
   }

   /**
    * Get the viewsheet table lens, with or without the touch row heights of an enlarged table
    * on a mobile device. The lens is cached and shared, so every caller states which heights it
    * wants: only the table model of a mobile enlarged view asks for {@code true}; exports,
    * printing and every other reader get the heights the author designed.
    * @param mobileMax <tt>true</tt> for the touch row heights.
    */
   public VSTableLens getVSTableLens(String name, boolean detail, float rscaleFont,
                                     boolean mobileMax) throws Exception
   {
      VSTableLens lens  = getBaseVSTableLens(name, detail);

      if(lens != null) {
         lens.setMobileMaxRows(mobileMax);
         lens.setRScaleFont(Float.isNaN(rscaleFont) ? vs.getRScaleFont() : rscaleFont);
      }

      return lens;
   }

   /**
    * Get the viewsheet table lens.
    * @param name the specified table data assembly name.
    * @param detail <tt>true</tt> if show detail, <tt>false</tt> otherwise.
    * @return the viewsheet table lens.
    */
   private VSTableLens getBaseVSTableLens(String name, boolean detail) throws Exception {
      int index = name.lastIndexOf('.');

      if(index >= 0) {
         ViewsheetSandbox box = getSandbox(name.substring(0, index));
         name = name.substring(index + 1);
         return box == null ? null : box.getVSTableLens(name, detail);
      }

      if(disposed) {
         return null;
      }

      VSAssembly assembly = vs.getAssembly(name);

      if(!(assembly instanceof DataVSAssembly)) {
         return null;
      }

      if(detail) {
         TableLens table = (TableLens) getData(name, true, DataMap.DETAIL);

         if(table == null) {
            return null;
         }

         return new VSTableLens(table);
      }
      else if(!(assembly instanceof TableDataVSAssembly)) {
         return null;
      }

      return getVSTableLens0(name, detail, true);
   }

   /**
    * Get the viewsheet table lens.
    *
    * @param name the specified table data assembly name.
    * @param detail <tt>true</tt> if show detail, <tt>false</tt> otherwise.
    * @param cache   <tt>true</tt> if result should be cached
    */
   private VSTableLens getVSTableLens0(String name, boolean detail,
                                       boolean cache) throws Exception
   {
      Object obj = dmap.get(name, DataMap.VSTABLE);
      final VSAssembly assembly = vs.getAssembly(name);

      // a view table whose formula a script timeout stopped is built again (bug #77949)
      if(AssetDataCache.isDebugData() || isDataExpired(name, DataMap.VSTABLE) ||
         obj instanceof TableLens lens && AssetDataCache.isStopped(lens))
      {
         obj = null;
      }

      if(obj == null) {
         long skippedLocks = getSkippedLockCount();
         lockRead();

         try {
            obj = dmap.get(name, DataMap.VSTABLE);

            if(AssetDataCache.isDebugData() || isDataExpired(name, DataMap.VSTABLE) ||
               obj instanceof TableLens lens && AssetDataCache.isStopped(lens))
            {
               obj = null;
            }

            if(obj == null) {
               TableDataVSAScriptable scriptable = null;

               try {
                  int type = detail ? DataMap.DETAIL : DataMap.NORMAL;
                  TableLens table = getTableData(name, type);
                  VariableTable variable = null;
                  Hashtable selections = null;

                  // no data available? clearing the data in gui might be better
                  if(table == null) {
                     XEmbeddedTable embedded = new XEmbeddedTable(new String[0], new Object[0][0]);
                     table = new XTableLens(embedded);
                  }
                  else {
                     DataVSAQuery query = (DataVSAQuery)
                        VSAQuery.createVSAQuery(this, assembly, DataMap.NORMAL);
                     VSTableLens vstable = query.getViewTableLens(table);
                     table = vstable.getTable();
                     variable = vstable.getLinkVarTable();
                     selections = vstable.getLinkSelections();
                  }

                  scriptable = (TableDataVSAScriptable) getScope().getVSAScriptable(name);

                  if(scriptable == null) {
                     return null;
                  }

                  scriptable.setTable(table);
                  TableLens table2 = table;

                  while((table2 instanceof TableFilter) &&
                        !(table2 instanceof RuntimeCalcTableLens))
                  {
                     table2 = ((TableFilter) table2).getTable();

                     if(table2 instanceof RuntimeCalcTableLens) {
                        // Bug #64633, need to reset the data array for calc tables if a new table
                        // is set
                        scriptable.clearDataArray();
                     }
                  }

                  // the script already failed in this export, don't fail the export on it again
                  int hint = isExportScriptFailed(name) ?
                     VSAssembly.NONE_CHANGED : executeScript(assembly);

                  if(hint != VSAssembly.NONE_CHANGED) {
                     scriptable.setDisableForm(true);
                     Object conn = getScope().getConnection();

                     if(conn instanceof DBScriptable) {
                        ((DBScriptable) conn).setScriptOver(true);
                     }

                     // runtime fields maybe cleared when execute script,
                     // so refresh to update runtimes.
                     if(assembly instanceof CrosstabVSAssembly) {
                        refreshMetaData(assembly);
                     }
                  }

                  VSTableLens vstable = new VSTableLens(scriptable.getTable());
                  vstable.setLinkVarTable(variable);
                  // feature1282052384195, set linked selection assemblies for the
                  // vstablelens, and if need to send the selection value as
                  // paramaters, we can use these assemblies to generate the
                  // selection paramaters.
                  vstable.setLinkSelections(selections);
                  obj = vstable;

                  if(assembly instanceof CrosstabVSAssembly &&
                     ((CrosstabVSAssemblyInfo) assembly.getInfo()).isDrillEnabled())
                  {
                     vstable.setCrosstabTree(((CrosstabVSAssembly) assembly).getCrosstabTree());
                  }

                  // see the finally block below
                  cache = cache && !isLockSkippedSince(skippedLocks);

                  if(cache && hint != VSAssembly.NONE_CHANGED) {
                     processChange0(name, hint, new ChangedAssemblyList());
                     obj = getVSTableLens0(name, detail, false);
                  }
               }
               catch(ConfirmException cex) {
                  cache = false;
                  throw cex;
               }
               catch(CancelledException cex2) {
                  cache = false;
                  throw cex2;
               }
               catch(Exception ex) {
                  // a table whose query failed with a lock stall must not leave a cached NULL,
                  // the next read would take it for no table instead of building it again (#77123)
                  // A lost swap file must fail the read, not turn into "no table" on the next
                  // read (it often appears mid-session on a table that rendered fine), and a
                  // retry only re-reads the missing file, so don't cache it either (#77908)
                  // Nor a script stopped by its timeout or a cancel, e.g. a freehand table's
                  // formula: the next read would take it for no table (#77949)
                  // Nor a table that failed to load in a scheduled run: a reader that swallowed
                  // it, e.g. an export precheck, would leave the export no table (#78071)
                  // Nor a failed update before the table's query
                  if(LockStallException.find(ex) != null ||
                     SwapFileReadException.find(ex) != null || ScriptTimeoutGuard.isStop(ex) ||
                     TableLoadException.find(ex) != null || isUpdateFailure(ex))
                  {
                     cache = false;
                  }

                  throw ex;
               }
               finally {
                  // Inside a script this thread proceeds without a sandbox lock it cannot get
                  // (see lockRead()), so a writer may have been changing the sandbox while the
                  // lens was built. Do not cache it or process the assembly's script changes
                  // then, or a lens built from state the writer is resetting would stay in dmap.
                  // The script reading Table.table keeps its own reference to it. (#76905)
                  cache = cache && !isLockSkippedSince(skippedLocks);
                  // The other direction is not guarded: a writer may cache a result built
                  // from state this script thread changed without the lock (e.g. its
                  // executeScript()). Accepted: script statements already ran without the
                  // sandbox lock (#52463), and this only happens in the contention case that
                  // used to deadlock.

                  if(cache) {
                     if(obj == null && VSUtil.isVSAssemblyBinding(assembly)) {
                        dmap.removeAll(name);
                        dKeyMap.removeAll(name);
                     }
                     else {
                        dmap.put(name, obj == null ? NULL : obj, DataMap.VSTABLE);
                        addDataKey(name, assembly, DataMap.VSTABLE);
                     }
                  }

                  if(scriptable != null) {
                     scriptable.setDisableForm(false);
                  }

                  Object conn = getScope().getConnection();

                  if(conn instanceof DBScriptable) {
                     ((DBScriptable) conn).setScriptOver(false);
                  }
               }
            }
         }
         finally {
            unlockRead();
         }
      }

      return NULL.equals(obj) ? null : (VSTableLens) obj;
   }

   /**
    * Execute assembly script.
    * @param assembly the specified assembly who may contain script.
    * @return changing hint of assembly info.
    */
   public int executeScript(VSAssembly assembly) throws Exception {
      return executeScript(assembly, false);
   }

   /**
    * Execute assembly script.
    * @param assembly the specified assembly who may contain script.
    * @return changing hint of assembly info.
    */
   public int executeScript(VSAssembly assembly, boolean skipForm) throws Exception {
      if(assembly == null) {
         return VSAssembly.NONE_CHANGED;
      }

      VSAssemblyInfo vinfo = assembly.getVSAssemblyInfo();

      if(vinfo == null) {
         return VSAssembly.NONE_CHANGED;
      }

      String script = vinfo.getScript();

      if(!vinfo.isScriptEnabled() || script == null || script.length() == 0) {
         dropTitleWrites(() -> beginTitleScript(assembly));
         return VSAssembly.NONE_CHANGED;
      }

      // this is ambiguous since we normally execute script before executing the
      // assembly (query). however, if the script access graph/dataset, we must
      // execute the chart first. to solve this we will need a pre and post script.
      if(JSTokenizer.containsTokens(script, "graph", "dataset")) {
         for(Assembly vsobj : vs.getAssemblies()) {
            if(vsobj instanceof ChartVSAssembly) {
               // make sure EGraph is available in script
               try {
                  getVGraphPair(vsobj.getAbsoluteName());
               }
               catch(Exception exc) {
                  LOG.debug("Failed to produce graph object for {}", vsobj.getAbsoluteName(), exc);
               }
            }
         }
      }

      VSAssemblyInfo ovinfo = (VSAssemblyInfo) vinfo.clone();

      Set<String> execAssemblies = ViewsheetSandbox.execAssemblies.get();

      // avoid recursive execution. script may be triggered from a script already
      // executing the script.
      if(execAssemblies.contains(assembly.getAbsoluteName())) {
         return VSAssembly.NONE_CHANGED;
      }

      execAssemblies.add(assembly.getAbsoluteName());
      TitleScript titleScript = beginTitleScript(assembly);

      try {
         // for Feature #26586, add javascript execution time record for current vs.

         ProfileUtils.addExecutionBreakDownRecord(getTopBoxID(),
            ExecutionBreakDownRecord.JAVASCRIPT_PROCESSING_CYCLE, args -> {
               getScope().execute(script, vinfo.getName(), skipForm);
            });

         //getScope().execute(script, vinfo.getName());
      }
      catch(ScriptException ex) {
         // only inside an export (see skipScriptErrorsForExport()); anywhere else rethrown as is
         if(!skipExportScriptError(assembly, ex)) {
            throw ex;
         }
      }
      finally {
         execAssemblies.remove(assembly.getAbsoluteName());
         endTitleScript(titleScript);
      }

      return ovinfo.copyInfo(vinfo);
   }

   // whether scripts changed the assembly's rich title
   private static boolean isTitleScripted(VSAssembly assembly) {
      RichTitle title = getRichTitle(assembly);
      return title != null && title.hasOverrides();
   }

   // the rich title of an assembly, or null when it has none or can't show one
   private static RichTitle getRichTitle(Assembly assembly) {
      RichTitleAssemblyInfo host = RichTitleAssemblyInfo.of(assembly);
      return host == null ? null : host.getRichTitle();
   }

   /**
    * Starts a run of an assembly's script: its writes to rich titles replace those of its last
    * run. Always pair with {@link #endTitleScript}.
    */
   public TitleScript beginTitleScript(VSAssembly assembly) {
      return TitleScript.begin(
         new TitleWriter(TitleWriter.Kind.ASSEMBLY, assembly.getAbsoluteName()),
         getRichTitle(assembly));
   }

   /**
    * Starts a run of the onInit or the onLoad script, as for an assembly's.
    */
   public TitleScript beginTitleScript(TitleWriter.Kind kind) {
      return TitleScript.begin(
         new TitleWriter(kind, vs.isEmbedded() ? vs.getAbsoluteName() : null), null);
   }

   /**
    * Ends a run of a script and tests the rules of the rich titles it changed.
    */
   public void endTitleScript(TitleScript script) {
      script.end(this::getScriptedTitles);
      updateWrittenTitles();
   }

   /**
    * Drops what a script that is gone or off wrote to rich titles.
    */
   private void dropTitleWrites(Supplier<TitleScript> script) {
      if(!getScriptedTitles().isEmpty()) {
         endTitleScript(script.get());
      }
   }

   private String getAbsoluteName(String name) {
      return vs.isEmbedded() ? vs.getAbsoluteName() + "." + name : name;
   }

   // the rich titles of this viewsheet and the embedded ones that scripts may have written to
   private List<RichTitle> getScriptedTitles() {
      return disposed || vs == null ? List.of() : Arrays.stream(vs.getAssemblies(true))
         .map(ViewsheetSandbox::getRichTitle)
         .filter(title -> title != null && title.isScriptable())
         .toList();
   }

   /**
    * Tests the rules of every rich title a script changed since the last call again, in this
    * viewsheet and the ones embedded in it. Call it after running a script.
    */
   public void updateWrittenTitles() {
      if(disposed || vs == null) {
         return;
      }

      for(Assembly assembly : vs.getAssemblies(true)) {
         RichTitleAssemblyInfo host = RichTitleAssemblyInfo.of(assembly);

         if(host == null || !host.takeTitleWritten()) {
            continue;
         }

         VSAssembly titled = (VSAssembly) assembly;
         Viewsheet cvs = titled.getViewsheet();
         ViewsheetSandbox box = cvs == vs || !cvs.isEmbedded() ? this :
            getSandbox(cvs.getAbsoluteName());

         if(box != null) {
            RichTitle rt = host.getRichTitle();
            box.matchRichTitle(titled, rt);
            // only cached data, a script may run inside a data fetch
            box.updateRichTitlePresence(titled, rt, true);
         }
      }
   }

   /**
    * Mark a table to ignore the time limit check.
    * @param name the specified assembly name.
    * @param limited <tt>true</tt> to check the time limit, <tt>false</tt>
    * otherwise.
    */
   public void setTimeLimited(String name, boolean limited) {
      int index = name.lastIndexOf('.');

      if(index >= 0) {
         ViewsheetSandbox box = getSandbox(name.substring(0, index));
         name = name.substring(index + 1);
         box.setTimeLimited(name, limited);
         return;
      }

      if(limited) {
         nolimit.remove(name);
      }
      else {
         nolimit.add(name);
      }
   }

   /**
    * Check if time limit should be applied to an assembly.
    * @param name the specified assembly name.
    * @return <tt>true</tt> to check the time limit, <tt>false</tt> otherwise.
    */
   public boolean isTimeLimited(String name) {
      int index = name.lastIndexOf('.');

      if(index >= 0) {
         ViewsheetSandbox box = getSandbox(name.substring(0, index));
         name = name.substring(index + 1);
         return box.isTimeLimited(name);
      }

      return !nolimit.contains(name);
   }

   /**
    * Get the data of an assembly.
    * @param name the name of the specified assembly.
    * <tt>false</tt> otherwise.
    * @return the data of the assembly.
    */
   public Object getData(String name) throws Exception {
      return getData(name, true, DataMap.NORMAL);
   }

   /**
    * Get the data of an assembly.
    * @param name the name of the specified assembly.
    * @param initial <tt>true</tt> if initialize data when data not available,
    * <tt>false</tt> otherwise.
    * @return the data of the assembly.
    */
   public Object getData(String name, boolean initial, int type) throws Exception {
      return getData(name, initial, type, null);
   }

   /**
    * Get the data of an assembly, and optionally report whether the fetch that produced it may
    * have been cut short by a cancel of the assembly's own QueryManager (#78033).
    * @param name the name of the specified assembly.
    * @param initial <tt>true</tt> if initialize data when data not available,
    * <tt>false</tt> otherwise.
    * @param cutFlag when non-null, {@code cutFlag[0]} is set to {@code true} if this call's own
    * fetch (not a cache hit -- a cut result is never cached, so a cache hit always leaves this
    * {@code false}) was flagged as possibly cut short by such a cancel, {@code false} otherwise.
    * Callers that care must pass a fresh single-element array and read it only after this method
    * returns normally.
    * @return the data of the assembly.
    */
   public Object getData(String name, boolean initial, int type, boolean[] cutFlag) throws Exception {
      int index = name.lastIndexOf('.');

      if(index >= 0) {
         ViewsheetSandbox box = getSandbox(name.substring(0, index));

         if(box == null) {
            return null;
         }

         name = name.substring(index + 1);
         // Release outer sandbox locks during sub-sandbox data fetch to prevent blocking
         // background threads (e.g. TableMetaDataRepository.shrink) that need a read lock.
         // The outer sandbox's state is not mutated during a sub-sandbox data fetch, so it
         // is safe to release outer locks here. This mirrors the pattern in doExecuteData(). (74129)
         try {
            unlockAll();
            return box.getData(name, initial, type, cutFlag);
         }
         finally {
            restoreLocks();
         }
      }

      if(disposed) {
         return null;
      }

      boolean isOptionData = name.contains(FORM_OPTION);
      String ass = isOptionData ? name.split("\\^")[0] : name;
      final VSAssembly assembly = vs.getAssembly(ass);

      if(assembly == null) {
         return null;
      }

      if(type == DataMap.NORMAL && isCard(assembly)) {
         return getCardValue(name, (TextVSAssembly) assembly, initial, cutFlag);
      }

      Object obj = dmap.get(name, type);

      // a table whose formula a script timeout stopped is computed again, like a cancelled
      // one (bug #77949), and so is the chart data set of such a table (bug #78134), or of a
      // table another assembly's query manager cancelled (bug #78342)
      if(AssetDataCache.isDebugData() || isDataExpired(name, type) ||
         obj instanceof TableLens lens &&
         (AssetDataCache.isCancelled(lens) || AssetDataCache.isStopped(lens)) ||
         obj instanceof VSDataSet dataSet &&
         (AssetDataCache.isStopped(dataSet.getTable()) ||
          AssetDataCache.isDataSetCancelled(dataSet)))
      {
         obj = null;
      }

//      obj = null;

      if(obj == null && initial) {
         boolean cache = true;
         Exception failure = null;
         boolean inExec = JavaScriptEngine.getExecScriptable() != null;
         long skippedLocks = getSkippedLockCount();

         // if called from script, the locking should already be in place. lock it again
         // may cause deadlock if the processing is started in a separate thread. (52463)
         if(!inExec) {
            lockRead();
         }

         try {
            long ts1 = System.currentTimeMillis();
            boolean[] cancelled = { false, false };

            obj = executeDataAfterChangeCancel(name, type, cancelled);
            Long ts = tmap.get(name);

            // a cancel of the assembly's query manager while the data was fetched or read,
            // e.g. by the next query of a brushed chart, cuts the data short or leaves none,
            // so it's not the data. Don't cache it, and run the query again once if only
            // other queries of the assembly cancelled it and it wasn't reset since (#78033)
            if(cancelled[0] && cancelled[1] && (ts == null || ts1 >= ts)) {
               obj = executeDataAfterChangeCancel(name, type, cancelled);
               ts = tmap.get(name);
            }

            if(cancelled[0]) {
               cache = false;
            }

            // report this call's own final cut status to a caller that asked for it (#78033),
            // e.g. VGraphPair.initGraph0() deciding whether to trust the VGraphPair it is about
            // to bake this result into -- even after the one retry above, the result may still
            // be cut, and cache=false alone doesn't reach a caller that isn't the dmap cache.
            if(cutFlag != null) {
               cutFlag[0] = cancelled[0];
            }

            // do not cache executing result if query should be discarded
            // when executing the query
            if((type & DataMap.DETAIL) == 0 && ts != null && ts1 < ts) {
               cache = false;
            }
         }
         catch(ConfirmException | CancelledException cex) {
            cache = false;
            throw cex;
         }
         catch(MVExecutionException ex) {
            // the MV query wraps every failure of its job, e.g. XJobPool, so unavailable data
            // (a lock stall, a lost swap file, a scheduled load failure) or a stopped script
            // arrives here too. The MV isn't broken: don't cache it as no data (#77908,
            // #78071, #77949), and don't recreate the MV on demand, which would return no
            // data to this reader without an error (#78450)
            if(DataUnavailable.find(ex) != null || TableLoadException.find(ex) != null ||
               ScriptTimeoutGuard.isStop(ex))
            {
               cache = false;
               throw ex;
            }

            boolean ondemand = "true".equals(
               SreeEnv.getProperty("mv.ondemand")) &&
               vs.getViewsheetInfo().isMVOnDemand() &&
               // export is not interactive and should not trigger a mv on demand
               exportFormat == null;

            if(ondemand) {
               recreateMVOnDemand();
               LOG.debug("Problem with existing materialized view, recreating: {}", name, ex);
            }
            else {
               LOG.warn("Failed to query materialized view: {}", name, ex);
               CoreTool.addUserMessage(ex.getMessage());

               // error should be shown to user
               failure = ex;
               throw ex;
            }
         }
         catch(Exception ex) {
            // a query that failed with a lock stall must not leave a cached NULL, the next
            // read would take it for no data instead of running the query again (#77123)
            // A lost swap file must fail every read until it is rebuilt, never substitute no
            // data (it often appears mid-session on an assembly that rendered fine), and a
            // retry only re-reads the missing file, so don't cache it either. Other failures
            // are still cached as NULL, so e.g. a slow failing SQL query is not re-run on
            // every read (#77908). A script stopped by its timeout or a cancel is not cached
            // either, e.g. a freehand table's formula, or it would read as no data (#77949)
            // Nor a load failure of a scheduled run, which only a reader that must fail gets:
            // a reader that swallowed it, e.g. an export precheck, would leave the next one
            // no data (#78071)
            // Nor a failed update before the query, e.g. a chart title expression
            if(LockStallException.find(ex) != null || SwapFileReadException.find(ex) != null ||
               ScriptTimeoutGuard.isStop(ex) ||
               TableLoadException.find(ex) != null || isUpdateFailure(ex))
            {
               cache = false;
            }

            failure = ex;
            throw ex;
         }
         finally {
            // a query run without a sandbox lock it asked for (script thread, see lockRead(),
            // or any thread whose restoreLocks() failed) may have overlapped a writer, don't
            // cache its result (#76905, #77153)
            if(isLockSkippedSince(skippedLocks)) {
               cache = false;
            }

            // @by larryl, optimization, for selection data, the same table
            // is used again and again. For a large tree, the getObject could
            // get expensive if the table lens is nested very deep.
            if(cache) {
               if(obj == null && VSUtil.isVSAssemblyBinding(assembly)) {
                  dmap.removeAll(name);
                  dKeyMap.removeAll(name);
               }
               else {
                  Object none = failure != null && assembly instanceof ChartVSAssembly ?
                     new DataFailure(failure) : NULL;
                  dmap.put(name, obj == null ? none : obj, type);
                  addDataKey(name, assembly, type);
               }
            }

            if(!inExec) {
               unlockRead();
            }
         }
      }

      return NULL.equals(obj) || obj instanceof DataFailure ? null : obj;
   }

   private static boolean isCard(Assembly assembly) {
      return assembly instanceof TextVSAssembly text &&
         ((TextVSAssemblyInfo) text.getVSAssemblyInfo()).isCard();
   }

   /**
    * Check if a query of a KPI card was cancelled. The other assemblies go on then, as beside a
    * text, whose cancelled query gives no data and throws nothing.
    */
   private boolean isCancelledCard(AssemblyEntry entry, Exception ex) {
      return ex instanceof CancelledException && isCard(vs.getAssembly(entry));
   }

   /**
    * Get the value of a KPI card, and hand all the card's data to it. The numbers before stay if
    * newer work cancels the read, and go if anything else does.
    */
   private Object getCardValue(String name, TextVSAssembly card, boolean initial,
                               boolean[] cutFlag) throws Exception
   {
      TextVSAssemblyInfo info = (TextVSAssemblyInfo) card.getVSAssemblyInfo();
      Set<String> reading = readingCards.get();

      // the target or a condition of the card reads the card
      if(!reading.add(card.getAbsoluteName())) {
         return info.getCardData() == null ? null : info.getCardData().value();
      }

      try {
         KpiCardData data = (KpiCardData) getData(name, initial, DataMap.CARD, cutFlag);

         data = data == null ? null : KpiCardVSAQuery.updateTargetLabel(info, data);

         // an equal one is no newer data, which would run the pieces again
         if(data != null && !data.equals(info.getCardData())) {
            info.setCardData(data);
         }

         return data == null ? null : data.value();
      }
      catch(ChangeCancelledException ex) {
         // the newer request brings the new ones
         if(info.getCardData() == null) {
            throw ex;
         }

         LOG.debug("The card {} keeps its data, its query was cancelled", name, ex);
         return info.getCardData().value();
      }
      catch(CancelledException ex) {
         // unless another request has read them meanwhile
         if(!disposed && dmap.get(name, DataMap.CARD) == null) {
            info.setCardData(null);
            card.setValue(null);
         }

         throw ex;
      }
      finally {
         reading.remove(card.getAbsoluteName());

         if(reading.isEmpty()) {
            readingCards.remove();
         }
      }
   }

   /**
    * Check if a failure of a card is the first one of a request, which can read a card twice.
    * @param request the list that collects the failures of the request, null outside of one.
    */
   boolean isFirstCardFailure(String name, List<Exception> request) {
      WeakReference<List<Exception>> last = request == null ? cardFailures.remove(name) :
         cardFailures.put(name, new WeakReference<>(request));
      return request == null || last == null || last.get() != request;
   }

   private static boolean isReadingCard(VSAssembly assembly) {
      boolean reading = readingCards.get().contains(assembly.getAbsoluteName());

      if(!reading && readingCards.get().isEmpty()) {
         readingCards.remove();
      }

      return reading;
   }

   /**
    * Read all the data of a KPI card that is not in the viewsheet, e.g. one being edited. Its
    * settings, binding and conditions count, not those of the text of the same name. Nothing is
    * kept, and the open dashboard doesn't change. The format and the drill of the value go to the
    * draft, which also gets a binding of its own.
    *
    * @return the data. Its error says what could not be read, also if the table is gone.
    * @throws CancelledException if the read was cancelled by the next one of the same name or by any
    * change of the open dashboard. No other read follows then, so the caller has to ask again.
    */
   public KpiCardData readCard(TextVSAssembly draft) throws Exception {
      boolean inExec = JavaScriptEngine.getExecScriptable() != null;
      KpiCardVSAQuery query;

      if(!inExec) {
         lockWrite();
      }

      try {
         Exception unbound = null;

         if(draft.getScalarBindingInfo() != null) {
            // a clone of the open card shares the values of its binding
            ScalarBindingInfo binding = KpiTableQuery.copy(draft.getScalarBindingInfo());
            draft.setScalarBindingInfo(binding);

            try {
               executeDynamicValues(draft, binding.getDynamicValues());
               binding.update(vs);
            }
            catch(Exception ex) {
               // the query throws it again if it says nothing about the binding
               unbound = ex;
            }
         }

         query = new KpiCardVSAQuery(this, draft, true, unbound);
      }
      finally {
         if(!inExec) {
            unlockWrite();
         }
      }

      query.setMetadata("true".equals(getVariableTable().get("calc_metadata")));

      try {
         thisLock.unlockAll();
         return (KpiCardData) query.getData();
      }
      finally {
         thisLock.restoreLocks();
      }
   }

   /**
    * Get the failure of the query that left a chart without data. {@link #getData} throws it
    * once, then returns <tt>null</tt> without running the query again until the data is reset.
    * @param name the specified chart name.
    * @param type the data type.
    * @return the failure, or <tt>null</tt> if the query did not fail or was not run.
    */
   public Exception getDataFailure(String name, int type) {
      int index = name.lastIndexOf('.');

      if(index >= 0) {
         ViewsheetSandbox box = getSandbox(name.substring(0, index));
         return box == null ? null : box.getDataFailure(name.substring(index + 1), type);
      }

      // an expired entry says nothing about the current chart
      return !disposed && dmap.get(name, type) instanceof DataFailure failed &&
         !isDataExpired(name, type) ? failed.failure() : null;
   }

   /**
    * Get the values of a chart's measures over the newest period of its date comparison and over
    * the period it is compared with. They are taken from the chart's own data when its points can
    * be added up, else from one more query for all measures, and kept until the data is reset.
    * @param name the specified chart name.
    * @return the values, or null if no date comparison is applied to the chart or they could
    *         not be read. A lost lock, a cancel, a stopped script and unavailable data, e.g. a
    *         failed table load of a scheduled run, are rethrown.
    */
   public DateComparisonPeriodValues getDateComparisonPeriods(String name) {
      int index = name.lastIndexOf('.');

      if(index >= 0) {
         ViewsheetSandbox box = getSandbox(name.substring(0, index));

         if(box == null) {
            return null;
         }

         // as getData()
         try {
            unlockAll();
            return box.getDateComparisonPeriods(name.substring(index + 1));
         }
         finally {
            restoreLocks();
         }
      }

      if(disposed || !(vs.getAssembly(name) instanceof ChartVSAssembly chart)) {
         return null;
      }

      DateComparisonPeriodValues.Request request =
         DateComparisonPeriodValues.Request.create(chart, vs, new Date());

      if(request == null) {
         return null;
      }

      Object kept = dmap.get(name, DataMap.PERIOD);

      if(kept instanceof DateComparisonPeriodValues values &&
         values.getSignature().equals(request.signature()))
      {
         return values;
      }

      if(kept instanceof NoPeriods none && none.signature().equals(request.signature())) {
         return null;
      }

      if(getDataFailure(name, DataMap.NORMAL) != null) {
         return null;
      }

      Boolean qcancel = VSAQuery.Q_CANCEL.get();

      try {
         // leave the chart's other queries running
         VSAQuery.Q_CANCEL.set(Boolean.FALSE);
         DateComparisonPeriodValues values = addPeriodPoints(name, chart, request);
         return values != null ? values : queryPeriods(name, chart);
      }
      catch(ConfirmException | LockRestoreException | CancelledException ex) {
         throw ex;
      }
      catch(Exception ex) {
         ScriptTimeoutGuard.rethrowStop(ex);
         DataUnavailable.rethrow(ex);
         TableLoadException.rethrow(ex);
         LOG.warn("Failed to read the compared periods of {}: {}", name, ex.getMessage());
         LOG.debug("Failed to read the compared periods of {}", name, ex);
         return null;
      }
      finally {
         if(qcancel == null) {
            VSAQuery.Q_CANCEL.remove();
         }
         else {
            VSAQuery.Q_CANCEL.set(qcancel);
         }
      }
   }

   /**
    * Add up the points of the chart by period.
    * @return the values, or null if the points can't give them.
    */
   DateComparisonPeriodValues addPeriodPoints(String name, ChartVSAssembly chart,
                                              DateComparisonPeriodValues.Request request)
      throws Exception
   {
      if(!request.canAddPoints(chart) ||
         new ChartVSAQuery(this, name, false).createPostConds() != null)
      {
         return null;
      }

      long start = System.currentTimeMillis();
      long skippedLocks = getSkippedLockCount();
      boolean[] cut = { false };
      Object data = getData(name, true, DataMap.NORMAL, cut);

      if(cut[0] || !(data instanceof VSDataSet set)) {
         return null;
      }

      DateComparisonPeriodValues values = DateComparisonPeriodValues.addPoints(
         request, chart.getVSChartInfo(), set.getTable());

      if(values != null) {
         keepPeriods(name, values, start, skippedLocks);
      }

      return values;
   }

   /**
    * Query the measures of a chart by period.
    */
   DateComparisonPeriodValues queryPeriods(String name, ChartVSAssembly chart)
      throws Exception
   {
      Set<String> reading = readingPeriods.get();
      boolean outer = reading == null;
      String key = chart.getAbsoluteName();

      if(outer) {
         reading = new HashSet<>();
      }
      else if(reading.contains(key)) {
         return null;
      }

      long cancels = getQueryManager(name).getCancelCount();
      boolean inExec = JavaScriptEngine.getExecScriptable() != null;

      // can throw, so before anything is set on the thread
      if(!inExec) {
         lockRead();
      }

      // the user sees the failures of the chart's own query only
      List<Exception> exceptions = WorksheetService.ASSET_EXCEPTIONS.get();
      WorksheetService.ASSET_EXCEPTIONS.remove();
      reading.add(key);

      if(outer) {
         readingPeriods.set(reading);
      }

      NoPeriods none = null;
      long start = System.currentTimeMillis();
      long skippedLocks = getSkippedLockCount();

      try {
         DateComparisonPeriodValues.Request request =
            DateComparisonPeriodValues.Request.create(chart, vs, new Date());
         none = request == null ? null : new NoPeriods(request.signature());
         boolean[] cancelled = { false, false };
         Object data = executeDataAfterChangeCancel(name, DataMap.PERIOD, cancelled);

         if(cancelled[0] && cancelled[1]) {
            data = executeDataAfterChangeCancel(name, DataMap.PERIOD, cancelled);
         }

         if(cancelled[0]) {
            return null;
         }

         if(!(data instanceof DateComparisonPeriodValues values)) {
            // metadata asked for by this read only
            if(none != null && !"true".equals(getVariableTable().get("calc_metadata"))) {
               keepPeriods(name, none, start, skippedLocks);
            }

            return null;
         }

         keepPeriods(name, values, start, skippedLocks);
         return values;
      }
      catch(Exception ex) {
         // a cancelled statement can end in any error
         if(none != null && isLastingFailure(ex) &&
            getQueryManager(name).getCancelCount() == cancels)
         {
            keepPeriods(name, none, start, skippedLocks);
         }

         throw ex;
      }
      finally {
         if(!inExec) {
            unlockRead();
         }

         if(exceptions != null) {
            WorksheetService.ASSET_EXCEPTIONS.set(exceptions);
         }

         reading.remove(key);

         if(outer) {
            readingPeriods.remove();
         }
      }
   }

   /**
    * Check if a failed query would fail again, i.e. it was not stopped or cancelled and its
    * data is not just unavailable, see getData().
    */
   private static boolean isLastingFailure(Exception ex) {
      return !(ex instanceof ConfirmException) && !(ex instanceof LockRestoreException) &&
         !(ex instanceof CancelledException) && !ScriptTimeoutGuard.isStop(ex) &&
         DataUnavailable.find(ex) == null && TableLoadException.find(ex) == null;
   }

   /**
    * Cache the values, or that there are none, unless the chart was reset or changed since the
    * start.
    */
   private void keepPeriods(String name, Object values, long start, long skippedLocks)
   {
      Long reset = tmap.get(name);

      if((reset == null || start >= reset) && !isLockSkippedSince(skippedLocks)) {
         dmap.put(name, values, DataMap.PERIOD);
      }
   }

   /**
    * Cached in place of the data of a chart whose query failed, read as no data by getData().
    */
   private record DataFailure(Exception failure) {
   }

   /**
    * Cached in place of the period values of a chart whose period query failed or had no data.
    */
   private record NoPeriods(String signature) {
   }

   /**
    * Remove and recreate the MV for this viewsheet.
    */
   private void recreateMVOnDemand() {
      MVManager mgr = MVManager.getManager();
      String vsId = entry.toIdentifier();
      MVDef[] marr = mgr.list(false, def -> !def.isWSMV());

      // @by Chris Spagnoli, for Bug #7080
      // As MVManager.findRuntimeMV() runs a background thread which invokes
      // MVMetaData.isRegistered(), delay invoking MVMetaData.unregister(),
      // until that background thread finishes.
      while(mgr.isPending(entry, (XPrincipal) user)) {
         try {
            Thread.sleep(100);
         } catch(Exception ex) {}
      }

      for(MVDef mv : marr) {
         if(mv.getMetaData().isRegistered(vsId)) {
            mgr.remove(mv, vsId);
            LOG.debug("Viewsheet {} unregistered from materialized view {} " +
                         "for on-demand recreation.", vsId, mv.getName());
         }
      }

      // mv creation triggered in findRuntimeMV
      entry.setProperty("mv_creation_failed", null);
      mgr.findRuntimeMV(entry, vs, "__anyv__", "__anyt__",
                        (XPrincipal) user, this, isRuntime());
   }

   /**
    * Drop the full-data (binding) result cached for an assembly, leaving its other results.
    * @param name the specified assembly name.
    */
   public void removeBindingData(String name) {
      if(dmap != null) {
         dmap.remove(name, DataMap.BINDING);
      }
   }

   /**
    * Get the row limit that was applied to the data an output assembly's value was last computed
    * from, whatever set it: a data source, a query's or table's max rows, or the server.
    * @param name the name of an output assembly of this viewsheet.
    * @return the applied max rows, or 0 if the data was not cut.
    */
   public int getOutputAppliedMaxRows(String name) {
      return outputMaxRows.getOrDefault(name, 0);
   }

   void setOutputAppliedMaxRows(String name, int max) {
      if(max > 0) {
         outputMaxRows.put(name, max);
      }
      else {
         outputMaxRows.remove(name);
      }
   }

   /**
    * Reset the data map.
    * @param name the specified assembly name.
    */
   public void resetDataMap(String name) {
      resetDataMap(name, ALL);
   }

   /**
    * Drop the cached list data of a Form table column's combo box option. {@code executeView}
    * restores a runtime option's list from this entry, and no reset of the assembly's own data
    * clears it, so a column option that was rewritten would otherwise get its old list back.
    * @param name the specified Form table name.
    * @param index the column's index in the table's full column selection.
    */
   public void resetFormOptionData(String name, int index) {
      resetDataMap(name + "^" + index + "^" + FORM_OPTION);
   }

   /**
    * Reset the data map.
    * @param name the specified assembly name.
    * @param type result type defined in DataMap.
    */
   public void resetDataMap(String name, int type) {
      int index = name.lastIndexOf('.');

      if(index >= 0) {
         ViewsheetSandbox box = getSandbox(name.substring(0, index));

         if(box != null) {
            name = name.substring(index + 1);
            box.resetDataMap(name, type);
         }

         return;
      }

      if(dmap != null && type == ALL) {
         dmap.removeAll(name);
         dKeyMap.removeAll(name);
      }
      else if(dmap != null && type != ALL) {
         dmap.remove(name, type);
         dKeyMap.removeAll(name);
      }
   }

   /**
    * Triggered when viewsheet action performed.
    * @param evt the specified action event.
    */
   @Override
   public void actionPerformed(ActionEvent evt) {
      if(disposed) {
         return;
      }

      int id = evt.getID();
      String cmd = evt.getActionCommand();

      // @by yanie: bug1419286445193
      // We should not reset the scope to null in this case,
      // otherwise, the oninit execution will be lost.
      // scope = null;
      // @by stephenwebster, For bug1431372698031
      // scope AND init scope should be reset, thus causing oninit
      // to re-execute, @see resetScope below.
      // in runtime, adding/removing is either annotation or adhoc filter, should not
      // force onInit to run again. (61106)
      boolean resetScope = !isRuntime();

      if(wbox != null) {
         wbox.resetDefaultColumnSelection();
      }

      if(id == Viewsheet.ADD_ASSEMBLY) {
         VSAssembly assembly = vs.getAssembly(cmd);

         if(assembly != null) {
            reset0(assembly, new ChangedAssemblyList(), assembly instanceof Viewsheet);
         }

         if(AnnotationVSUtil.isAnnotation(assembly)) {
            resetScope = false;
         }
      }
      else if(id == Viewsheet.REMOVE_ASSEMBLY) {
         removeItemOfVariableTable(cmd);
         dmap.removeAll(cmd);
         outputMaxRows.remove(cmd);
         dKeyMap.removeAll(cmd);
         readTimes.removeAll(cmd);
         tmap.remove(cmd);
         vset.remove(cmd);
         images.remove(cmd);
         painters.remove(cmd);
         clearGraph(cmd);
         nolimit.remove(cmd);
         // when remove a viewsheet, remove all the inner viewsheets'
         // sandbox, so that when readd the viewsheet, the inner viewsheets'
         // sandbox will be recreated, fix bug1255517167386
         removeSandbox(cmd);
         QueryManager qmgr = qmgrs.remove(cmd);

         if(qmgr != null) {
            qmgr.cancel();
         }

         // matched again when the charts are next updated
         TitleScript.begin(
            new TitleWriter(TitleWriter.Kind.ASSEMBLY, getAbsoluteName(cmd)), null)
            .end(this::getScriptedTitles);
      }
      else if(id == Viewsheet.RENAME_ASSEMBLY) {
         int index = cmd.indexOf('^');
         String oname = cmd.substring(0, index);
         String nname = cmd.substring(index + 1);
         getScriptedTitles().forEach(
            title -> title.renameWriter(getAbsoluteName(oname), getAbsoluteName(nname)));

         dmap.rename(oname, nname);
         dKeyMap.rename(oname, nname);
         readTimes.rename(oname, nname);
         Integer max = outputMaxRows.remove(oname);
         setOutputAppliedMaxRows(nname, max == null ? 0 : max);

         Object obj = tmap.remove(oname);

         if(obj != null) {
            tmap.put(nname, (Long) obj);
         }

         QueryManager qmgr = qmgrs.remove(oname);

         if(qmgr != null) {
            qmgrs.put(nname, qmgr);
         }

         boolean removed = nolimit.remove(oname);

         if(removed) {
            nolimit.add(nname);
         }

         obj = bmap.remove(oname);

         if(obj != null) {
            bmap.put(nname, (ViewsheetSandbox) obj);
         }

         obj = images.remove(oname);

         if(obj != null) {
            images.put(nname, (Image) obj);
         }

         obj = painters.remove(oname);

         if(obj != null) {
            painters.put(nname, (Painter) obj);
         }

         VGraphPair pair = pairs.remove(oname);
         graphLocks.remove(oname);

         if(pair != null) {
            pairs.put(nname, pair);
         }

         if(vset.contains(oname)) {
            vset.remove(oname);
            vset.add(nname);
         }

         if(!resetScope) {
            refreshAssemblyScriptable(oname);
            refreshAssemblyScriptable(nname);
         }
      }
      else {
         resetScope = false;
      }

      if(!resetScope &&
         (id == Viewsheet.ADD_ASSEMBLY || id == Viewsheet.REMOVE_ASSEMBLY))
      {
         refreshAssemblyScriptable(cmd);
      }

      // @by yanie: bug1419286445193
      // Don't set the scope to null to reinit, but just update the assemblies'
      // VSAScriptable
      // @by stephenwebster, For bug1431372698031
      // scope and init scope should be reset otherwise when add/del/rename
      // assembly, scriptables will not be associated with the correct scope.
      if(resetScope) {
         resetScope();
      }
   }

   /**
    * Refresh an assembly scriptable in both the active and initial scopes without
    * re-running onInit.
    */
   private void refreshAssemblyScriptable(String name) {
      ViewsheetScope currentScope = scope;
      ViewsheetScope currentInitScope = initScope;

      if(currentScope != null) {
         currentScope.refreshAssemblyScriptable(name);
      }

      if(currentInitScope != null && currentInitScope != currentScope) {
         currentInitScope.refreshAssemblyScriptable(name);
      }
   }

   /**
    * Clear a cached graph.
    */
   public void clearGraph(String name) {
      int index = name.lastIndexOf('.');

      if(index >= 0) {
         ViewsheetSandbox box = getSandbox(name.substring(0, index));
         name = name.substring(index + 1);
         box.clearGraph(name);
         return;
      }

      VGraphPair pair = pairs.remove(name);

      if(pair != null) {
         pair.cancel();
      }

      graphLocks.remove(name);
   }

   /**
    * Get the cached graph pair of a chart, without creating or initializing one. Unlike
    * {@link #getVGraphPair}, this never starts to build a graph and never replaces or cancels the
    * cached pair, so it is cheap and safe for a request (tooltip) that only makes sense for the
    * pair the chart areas were created from.
    *
    * @param name the chart name.
    *
    * @return the cached pair, or <tt>null</tt> if there is none (it is not created yet, or
    * has been cleared or garbage collected).
    */
   public VGraphPair peekVGraphPair(String name) {
      int index = name.lastIndexOf('.');

      if(index >= 0) {
         ViewsheetSandbox box = getSandbox(name.substring(0, index));
         return disposed || box == null ? null : box.peekVGraphPair(name.substring(index + 1));
      }

      return disposed ? null : pairs.get(name);
   }

   /**
    * Stop reusing the cached graph of a chart, so the next request builds it again. Unlike
    * clearGraph, the graph is not cancelled: its init may still be running, e.g. it runs the
    * chart's own script, which may be the caller (Bug #76862). Whichever pair is cached is
    * removed, even one being built from the new binding, which costs at most one more build.
    */
   public void removeGraph(String name) {
      int index = name.lastIndexOf('.');

      if(index >= 0) {
         ViewsheetSandbox box = getSandbox(name.substring(0, index));

         if(box != null) {
            box.removeGraph(name.substring(index + 1));
         }

         return;
      }

      pairs.remove(name);
   }

   /**
    * Clear a cached graph if chart descriptor changed.
    */
   public void clearGraphIfChanged(String name, ChartDescriptor cdesc) {
      VGraphPair pair = pairs.get(name);

      if(pair != null && !pair.isSameDescriptor(cdesc)) {
         pairs.remove(name);
         pair.cancel();
      }
   }

   /**
    * Save chart info as a flag to check if the data is expired.
    * @param name     the assembly name.
    * @param assembly the target assembly.
    * @param type     the data type.
    */
   private void addDataKey(String name, VSAssembly assembly, int type) {
      VSChartInfo cinfo = null;

      if(assembly instanceof ChartVSAssembly && type == DataMap.NORMAL) {
         cinfo = ((ChartVSAssembly) assembly).getVSChartInfo();
      }

      // the data of any assembly bound to a logical model depends on the union of the columns
      // bound by all assemblies, see VSUtil.shrinkTable (bug #79000)
      String unionKey = VSUtil.getShrinkUnionKey(getViewsheet());

      if(cinfo == null && unionKey == null) {
         return;
      }

      dKeyMap.put(name, new DataKey(cinfo, unionKey), type);
   }

   /**
    * If the chartinfo stored in dKeyMap is not equals to the latest one, which means
    * the data in datamap is not the latest data, then should execute to get the right data.
    * This is added to fix exceptions when change binding many times and quickly which may
    * cause execution order be mess like:
    *   action1 remove data
    *   action2 remove data
    *   action1 get data
    *   action2 get data
    * but normal order is: action1 remove-> get, action2 remove -> get.
    * @param name  the assembly name.
    * @param type  the data type.
    * @return
    */
   private boolean isDataExpired(String name, int type) {
      if(!(dKeyMap.get(name, type) instanceof DataKey key)) {
         return false;
      }

      VSAssembly assembly = getViewsheet().getAssembly(name);

      if(key.chartInfo != null && assembly instanceof ChartVSAssembly &&
         !Tool.equalsContent(((ChartVSAssembly) assembly).getVSChartInfo(), key.chartInfo))
      {
         return true;
      }

      // The data was computed over the union of the columns bound by all assemblies. If another
      // assembly changed that union (grew or shrunk it) the shared bound table joins different
      // entities now, so this data must be computed again, not stay stale until something else
      // happens to execute this assembly. Changes that keep the union (formats, titles) keep
      // the data. (bug #79000)
      return key.unionKey != null && !key.unionKey.equals(VSUtil.getShrinkUnionKey(getViewsheet()));
   }

   /**
    * What the data of an assembly was computed for: the chart info (charts) and the union of
    * the columns bound in the viewsheet (logical model viewsheets).
    */
   private static final class DataKey {
      DataKey(VSChartInfo chartInfo, String unionKey) {
         this.chartInfo = chartInfo;
         this.unionKey = unionKey;
      }

      private final VSChartInfo chartInfo;
      private final String unionKey;
   }

   /**
    * Update the meta data and execute dynamic values in all assemblies in
    * the viewsheet.
    */
   public void updateAssemblies() throws Exception {
      Assembly[] assemblies = vs.getAssemblies();

      for(int i = 0; i < assemblies.length; i++) {
         VSAssembly vsassembly = (VSAssembly) assemblies[i];
         updateAssembly(vsassembly, true);
      }
   }

   /**
    * Update assembly.
    */
   public void updateAssembly(String name) throws Exception {
      int index = name.lastIndexOf('.');

      if(index >= 0) {
         ViewsheetSandbox box = getSandbox(name.substring(0, index));
         name = name.substring(index + 1);

         if(disposed) {
            return;
         }

         box.updateAssembly(name);
         return;
      }

      VSAssembly assembly = vs.getAssembly(name);

      if(assembly != null) {
         updateAssembly(assembly);
      }
   }

   /**
    * Execute the data related dynamic values.
    */
   void updateAssembly(VSAssembly assembly) throws Exception {
      updateAssembly(assembly, false);
   }

   /**
    * Execute the data related dynamic values.
    * @param out <tt>true</tt> to include output dynamic values.
    */
   void updateAssembly(VSAssembly assembly, boolean out) throws Exception {
      if(disposed) {
         return;
      }

      ChartVSAssembly chart = assembly instanceof ChartVSAssembly
         ? (ChartVSAssembly) assembly : null;
      boolean dynamicBinding = chart != null && Arrays.stream(chart.getVSChartInfo().getRTFields())
         .filter(f -> f instanceof VSChartAggregateRef)
         .anyMatch(f -> ((VSChartAggregateRef) f).containsDynamic());

      // @by larryl, avoid infinite recursion, the dynamic value expression
      // may reference 'data', which would trigger the getData() and then
      // updateAssembly()
      if(execDValues.get() != Boolean.TRUE) {
         List<DynamicValue> values = excludeFooter(assembly, assembly.getDynamicValues());
         boolean readsPeriods = chart != null &&
            DateComparisonExpressions.uses(chart.getChartInfo().getRichTitle());
         // a title that reads the periods would ask for them again
         boolean title = !readsPeriods || readingPeriods.get() == null;
         RichTitleAssemblyInfo host = RichTitleAssemblyInfo.of(assembly);
         // else its values are view values
         boolean dataTimed = host != null && host.isTitleEvaluatedWithData();
         List<DynamicValue> titleValues = dataTimed ? host.getTitleDynamicValues() : List.of();

         if(!titleValues.isEmpty()) {
            // a failing title is presentation only, evaluate it apart so that an export can
            // skip it without stopping the other values (#82616)
            executeDynamicValues(assembly.getName(), exclude(values, titleValues));

            if(title && readsPeriods) {
               applyDateComparison(chart);
            }

            ScriptException titleFailure = runTitleValues(
               assembly.getName(), title ? titleValues : List.of());

            if(titleFailure != null) {
               throw titleFailure;
            }
         }
         else {
            executeDynamicValues(assembly.getName(), values);
         }

         if(dataTimed && title) {
            RichTitle rt = getRichTitle(assembly);
            matchRichTitle(assembly, rt);

            // only cached data: an update may run before the data is current (reset), and
            // inside the chart's own fetch there is none yet
            if(needsPresence(rt) && !isFetchingData(assembly)) {
               updateRichTitlePresence(assembly, rt, true);
            }
         }

         // the view reports what fails
         executeFooter(assembly, false);

         if(out) {
            values = assembly.getOutputDynamicValues();
            executeDynamicValues(assembly.getName(), values);
         }
      }

      refreshMetaData(assembly);

      // if binding changed by dynamic values, need to set the correct default format (48779).
      if(dynamicBinding) {
         GraphFormatUtil.fixDefaultNumberFormat(chart.getChartDescriptor(), chart.getVSChartInfo());
      }
   }

   /**
    * Runs the values of a title one by one, so that a failing one doesn't stop the others.
    * @return the first failure an export does not skip, or null; the caller decides what it fails.
    */
   private ScriptException runTitleValues(String name, List<DynamicValue> values)
      throws Exception
   {
      ScriptException failure = null;

      for(DynamicValue value : values) {
         try {
            executeDynamicValues(name, List.of(value));
         }
         catch(ScriptException ex) {
            if(skipExportDynamicValueError(name, ex)) {
               continue;
            }

            // a stop or a failed table load still ends the title at once
            if(ScriptTimeoutGuard.isStop(ex) || TableLoadException.find(ex) != null) {
               throw ex;
            }

            // run the later values too, so that none keeps an earlier state's value
            if(failure == null) {
               failure = ex;
            }
         }
      }

      return failure;
   }

   // the values without those of a chart's footer, which executeFooter() runs
   private static List<DynamicValue> excludeFooter(VSAssembly assembly,
                                                   List<DynamicValue> values)
   {
      return assembly instanceof ChartVSAssembly chart &&
         chart.getChartInfo().getFooter() != null ?
         exclude(values, chart.getChartInfo().getFooterDynamicValues()) : values;
   }

   /**
    * Runs the values of a chart's active footer one by one, after the title's, then tests its
    * rules. A failing value shows as missing and never costs the chart its plot. Only an export
    * or a scheduled run fails when the data a value reads is lost.
    * @param report true to log a failing value.
    */
   private void executeFooter(VSAssembly assembly, boolean report) throws Exception {
      if(!(assembly instanceof ChartVSAssembly chart) || !chart.getChartInfo().isFooterActive()) {
         return;
      }

      RichTitle footer = chart.getChartInfo().getFooter();

      if(DateComparisonExpressions.uses(footer)) {
         // a footer that reads the periods would ask for them again
         if(readingPeriods.get() != null) {
            return;
         }

         applyDateComparison(chart);
      }

      for(DynamicValue value : footer.getDynamicValues()) {
         try {
            executeDynamicValues(chart.getName(), List.of(value));
         }
         catch(Exception ex) {
            if(!isMissingFooterValue(ex)) {
               throw ex;
            }

            // an export also says so on the document
            if(ex instanceof ScriptException failure) {
               skipExportDynamicValueError(chart.getName(), failure);
            }

            // the scope has logged a script that failed
            if(report && (isDataLost(ex) || !(ex instanceof ScriptException))) {
               LOG.warn("Failed to run a value of the footer of {}: {}",
                        chart.getAbsoluteName(), ex.getMessage());
            }

            LOG.debug("A value of the footer of {} failed", chart.getAbsoluteName(), ex);
         }
      }

      try {
         matchRichTitle(chart, footer);
      }
      catch(Exception ex) {
         if(!isMissingFooterValue(ex)) {
            throw ex;
         }

         footer.clearMatches();
         LOG.warn("Failed to test the rules of the footer of {}", chart.getAbsoluteName(), ex);
      }
   }

   // whether a failed footer value shows as missing, false when the failure must be thrown
   private boolean isMissingFooterValue(Exception ex) {
      if(ScriptTimeoutGuard.isStop(ex) || CancelledException.find(ex) != null ||
         ex instanceof ConfirmException || ex instanceof LockRestoreException)
      {
         return false;
      }

      return !isDataLost(ex) || !isFailedByLostData();
   }

   private static boolean isDataLost(Exception ex) {
      return DataUnavailable.find(ex) != null || TableLoadException.find(ex) != null;
   }

   // whether the output must fail rather than leave out a value whose data is lost
   private boolean isFailedByLostData() {
      return exportScriptSkipDepth.get() > 0 || root.exportDepth.get() > 0 ||
         XSessionManager.isScheduler(getVariableTable());
   }

   private static List<DynamicValue> exclude(List<DynamicValue> values,
                                             List<DynamicValue> excluded)
   {
      List<DynamicValue> others = new ArrayList<>(values);
      others.removeIf(v -> excluded.stream().anyMatch(t -> t == v));
      return others;
   }

   /**
    * Apply a chart's own or shared date comparison to its fields, for a title that reads it.
    */
   private void applyDateComparison(ChartVSAssembly chart) throws Exception {
      String source = chart.getChartInfo().getComparisonShareFrom();

      // as far as getDesignDateComparison() follows a share
      for(int i = 0; i < 2 && !Tool.isEmptyString(source) &&
         vs.getAssembly(source) instanceof VSAssembly assembly &&
         assembly.getVSAssemblyInfo() instanceof DateCompareAbleAssemblyInfo info; i++)
      {
         DateComparisonInfo comparison = info.getDateComparisonInfo();

         if(comparison != null) {
            try {
               executeDynamicValues(source, comparison.getDynamicValues());
            }
            catch(ScriptException ex) {
               ScriptTimeoutGuard.rethrowStop(ex);
               // the source reports it
               LOG.debug("Failed to update the date comparison of {}", source, ex);
            }
         }

         source = info.getComparisonShareFrom();
      }

      refreshMetaData(chart);
   }

   /**
    * Remove the corresponding items in VariableTable
    */
   private void removeItemOfVariableTable(String assemblyName) {
      ViewsheetScope scope = getScope();
      VariableScriptable vscriptable = scope.getVariableScriptable();
      VariableTable vtable = (VariableTable) vscriptable.unwrap();

      if(vtable != null && vtable.contains(assemblyName)) {
         vtable.remove(assemblyName);
      }
   }

   /**
    * Shallow clone.
    */
   private ViewsheetSandbox getMVDisabledBox(VSAssembly assembly) {
      if(needMV()) {
         try {
            ViewsheetSandbox cloned = (ViewsheetSandbox) this.clone();
            cloned.mvDisabled = isMVDisabled() ||
               !VSUtil.isVSAssemblyBinding(assembly.getTableName());
            return cloned;
         }
         catch(Throwable ex) {
         }
      }

      return this;
   }

   /**
    * Refresh the column selection from meta data.
    */
   private void refreshMetaData(VSAssembly assembly) {
      if(disposed) {
         return;
      }

      ColumnSelection columns = new ColumnSelection();
      boolean inExec = JavaScriptEngine.getExecScriptable() != null;

      // @by stephenwebster, For Bug #1034
      // It is possible that query.getDefaultColumnSelection will throw a
      // RuntimeException. Though you would not normally handle this error
      // we cannot allow it to prevent an asset from opening.
      if(!inExec) {
         lockRead();
      }

      try {
         if(assembly instanceof DataVSAssembly) {
            // use cloned box, so will not need to lock it
            ViewsheetSandbox cloned = getMVDisabledBox(assembly);
            DataVSAQuery query = (DataVSAQuery) VSAQuery.createVSAQuery(
               cloned, assembly, DataMap.NORMAL);
            query.setShrinkTable(false);
            columns = query.getDefaultColumnSelection();
         }

         assembly.update(columns);
      }
      catch(ExpiredSheetException ex) {
         LOG.info("Viewsheet has expired: " + ex);
      }
      catch(LockRestoreException ex) {
         // not a meta data error: the sandbox lock this thread's callers hold was lost, so
         // they must not go on as if it were held, even while refreshing (77153)
         throw ex;
      }
      catch(Exception ex) {
         // @by stephenwebster, For Bug #1432
         // Ignore collection of this error while viewsheet is refreshing.
         if(isRefreshing()) {
            return;
         }

         if(ex instanceof ColumnNotFoundException) {
            throw ((ColumnNotFoundException) ex);
         }

         if(!(ex instanceof ConfirmException)) {
            if(ex instanceof BoundTableNotFoundException) {
               LOG.warn("Failed to update assembly when refreshing meta data: {}, {}",
                        assembly.getAssemblyEntry(), ex.getMessage());
            }
            else {
               LOG.warn("Failed to update assembly when refreshing meta data: {}, {}",
                        assembly.getAssemblyEntry(), ex.getMessage(), ex);
            }
         }

         List<Exception> exs = WorksheetService.ASSET_EXCEPTIONS.get();

         if(ex instanceof ConfirmDataException && assembly != null) {
            ConfirmDataException cex = (ConfirmDataException) ex;
            cex.setName(assembly.getAbsoluteName());
         }

         if(exs != null) {
            exs.add(ex);
         }
      }
      finally {
         if(!inExec) {
            unlockRead();
         }
      }
   }

   /**
    * Execute the data of an assembly.
    * @param name the name of the specified assembly.
    * @param cancelled set to whether the data may have been cut short by a cancel of the
    *                  assembly's query manager, and whether only other queries of the
    *                  assembly cancelled it, see VSAQuery.isDataCancelled().
    * @return execution result.
    */
   private Object executeData(String name, int type, boolean[] cancelled) throws Exception {
      cancelled[0] = cancelled[1] = false;

      if(disposed) {
         return null;
      }

      return GroupedThread.runWithRecordContext(
         () -> getLogRecords(name), () -> doExecuteData(name, type, cancelled));
   }

   /**
    * Execute the data of an assembly, see executeData(), and handle a cancel by newer work
    * (#78024):
    * - When only newer changes of the viewsheet or newer queries of the assembly (e.g. an
    *   export) cancelled it and a change reset the assembly, the newer request loads it, so a
    *   ChangeCancelledException tells this request to skip it and load its other assemblies.
    * - When they cancelled it without a reset, nothing else is known to load it to the client,
    *   so it runs again. The run again doesn't cancel the other queries of the assembly, so it
    *   can't cancel the newer query back and the two can't keep cancelling each other.
    * - Any other cancel (the user's, a drill's, a dispose) is thrown as is and stops the
    *   request.
    */
   private Object executeDataAfterChangeCancel(String name, int type, boolean[] cancelled)
      throws Exception
   {
      if(name.contains(FORM_OPTION)) {
         return executeData(name, type, cancelled);
      }

      QueryManager qmgr = getQueryManager(name);
      CancelledException cancel = null;
      Boolean qcancel = VSAQuery.Q_CANCEL.get();

      for(int attempt = 1; ; attempt++) {
         long[] counts = qmgr.getCancelCounts();
         long start = System.currentTimeMillis();
         Object data;

         // a run again leaves the queries of the assembly that cancelled it alone
         if(attempt > 1) {
            VSAQuery.Q_CANCEL.set(Boolean.FALSE);
         }

         try {
            data = executeData(name, type, cancelled);
         }
         catch(CancelledException ex) {
            if(disposed || !qmgr.isCancelledForNewerOnly(counts)) {
               throw ex;
            }

            // a reset in the same millisecond as the start may be this request's own, so only
            // a later one counts. A change whose cancel lands before its reset is run again,
            // which only costs a query, see below
            if(isResetAfter(name, start)) {
               throw new ChangeCancelledException(ex);
            }

            // every run again needs another newer change or query, i.e. one more event. Give
            // up on an assembly that they keep cancelling, e.g. a refresh timer faster than its
            // query, with a warning, not silently
            if(attempt >= MAX_CHANGE_CANCEL_ATTEMPTS) {
               LOG.warn("Query of {} cancelled by {} changes in a row, not run again",
                        name, attempt);
               CoreTool.addUserWarning(Catalog.getCatalog().getString(
                  "viewer.viewsheet.data.cancelledByChanges", name));
               throw new ChangeCancelledException(ex);
            }

            LOG.debug("Query of {} cancelled by newer work that doesn't reload it, run it again",
                      name);
            cancel = ex;
            continue;
         }
         finally {
            if(attempt > 1 && qcancel == null) {
               VSAQuery.Q_CANCEL.remove();
            }
            else if(attempt > 1) {
               VSAQuery.Q_CANCEL.set(qcancel);
            }
         }

         // the change reset the assembly while it ran again, e.g. its cancel landed before
         // its reset, so the change loads it and this run's data may be older
         if(cancel != null && isResetAfter(name, start)) {
            throw new ChangeCancelledException(cancel);
         }

         return data;
      }
   }

   /**
    * Check if the assembly was reset after the time, see reset().
    */
   private boolean isResetAfter(String name, long time) {
      Long ts = tmap.get(name);
      return ts != null && ts > time;
   }

   private Collection<?> getLogRecords(String name) {
      List<Object> records = new ArrayList<>();
      records.add(LogContext.ASSEMBLY.getRecord(name));

      if(wbox != null && wbox.getWSEntry() != null) {
         records.add(LogContext.WORKSHEET.getRecord(wbox.getWSEntry().getPath()));
      }

      return records;
   }

   /**
    * Check if an exception failed the update that runs before an assembly's query in
    * doExecuteData(), e.g. a chart title expression. No query ran, so it is not cached as no
    * data: every read of every data type fails alike until the cause is gone.
    */
   private static boolean isUpdateFailure(Exception ex) {
      return updateFailures.getIfPresent(ex) != null;
   }

   private Object doExecuteData(String name, int type, boolean[] cancelled) throws Exception {
      // execute combobox column option data
      if(name.contains(FORM_OPTION)) {
         String[] params = name.split("\\^");
         return getColumnOptionData(params[0], Integer.parseInt(params[1]), type);
      }

      VSAQuery query;
      VSAssembly assembly = vs.getAssembly(name);

      if(assembly == null) {
         return null;
      }

      boolean inExec = JavaScriptEngine.getExecScriptable() != null;

      // VSAQuery may modify underlying worksheet (especially chart), treat it as a write
      // to prevent conflicts
      if(!inExec) {
         lockWrite();
      }

      try {
         // a chart's update reads no rich title presence from the data fetched here; only a
         // title that reads presence checks the mark
         boolean marked = assembly instanceof ChartVSAssembly chart &&
            needsPresence(chart.getChartInfo().getRichTitle()) &&
            markFetchingData(assembly);

         try {
            // the periods are read from an updated chart, another update would expire its data
            if(type != DataMap.PERIOD) {
               updateAssembly(assembly);
            }
         }
         catch(Exception ex) {
            // no query ran, see isUpdateFailure()
            updateFailures.put(ex, Boolean.TRUE);
            throw ex;
         }
         finally {
            if(marked) {
               unmarkFetchingData(assembly);
            }
         }

         query = VSAQuery.createVSAQuery(this, assembly, type);
      }
      finally {
         if(!inExec) {
            unlockWrite();
         }
      }

      if("true".equals(getVariableTable().get("calc_metadata"))) {
         query.setMetadata(true);
      }

      Object result;

      // query.getData() submits to the AssetData thread pool and blocks in Processor.join()
      // until the query completes. If the caller (e.g. refreshViewsheet) holds the sandbox
      // write lock, that write lock is held for the full duration of the data fetch — blocking
      // background threads (e.g. TableMetaDataRepository.shrink) from acquiring a read lock.
      // Assembly mutations have already been done above under lockWrite(); the data fetch
      // itself does not mutate assembly state, so it is safe to release outer locks here.
      // This mirrors the same pattern used in getVGraphPair() for chart init. (74001)
      try {
         thisLock.unlockAll();

         if(assembly instanceof ListInputVSAssembly ||
            assembly instanceof TableVSAssembly &&
               ((TableVSAssemblyInfo) assembly.getInfo()).isForm())
         {
            getVariableTable().put("_FORM_", "true");
         }

         DataReadTime reads = DataReadTime.begin();

         try {
            result = query.getData();
         }
         finally {
            reads.endApart();
         }

         cancelled[0] = query.isDataCancelled(result);
         cancelled[1] = cancelled[0] && query.isFetchCancelledByQuery();

         if(result instanceof TableLens) {
            result = new TextSizeLimitTableLens((TableLens) result, Util.getOrganizationMaxCellSize());
         }

         execTS = System.currentTimeMillis();

         // sample data in place of a failed query and a cut result keep the time before
         if(!cancelled[0] && !reads.isFailed()) {
            if(result == null) {
               readTimes.remove(name, type);
            }
            else {
               readTimes.put(name, reads.get(), type);
            }
         }
      }
      finally {
         getVariableTable().remove("_FORM_");
         thisLock.restoreLocks();
      }

      return result;
   }

   /**
    * Get when the data a chart plots was last read.
    * @param name the name of the chart, with those of the viewsheets it is embedded in.
    * @return the older of its brushed and its whole data, or {@link DataTime#NONE}.
    */
   public DataTime getChartDataTime(String name) {
      long time = Stream.of(DataMap.NORMAL, DataMap.ZOOM)
         .mapToLong(type -> getReadTime(name, type))
         .filter(read -> read != DataReadTime.NONE).min().orElse(DataReadTime.NONE);
      return time > DataReadTime.NONE ? DataTime.of(time) : DataTime.NONE;
   }

   // when the data of an assembly in the data map was read
   private long getReadTime(String name, int type) {
      int index = name.lastIndexOf('.');

      if(index >= 0) {
         ViewsheetSandbox box = getSandbox(name.substring(0, index));
         return box == null ? DataReadTime.NONE :
            box.getReadTime(name.substring(index + 1), type);
      }

      return readTimes.get(name, type) instanceof Long time ? time : DataReadTime.NONE;
   }

   /**
    * Execute the view dynamic values of an assembly. The cell format values of a table,
    * crosstab or freehand table are evaluated here without a cell context, so a valid
    * reference to a cell (e.g. $total) or a bad expression fails here although the
    * rendering evaluates it per cell with a fallback (VSFormatTableLens). A failure of
    * such a value is therefore ignored (a stopped script is still rethrown) and does not skip the other values. Any other
    * value (object/title format, enabled, visible) still fails the call. The values of a rich
    * title that belongs to the view run one by one after the others, then its rules are tested,
    * and the first failure of them fails the call at the end.
    * @param name assembly name.
    * @param assembly the assembly.
    */
   public void executeViewDynamicValues(String name, VSAssembly assembly) throws Exception {
      if(isCard(assembly)) {
         // the pieces show the data, which nothing may have read since the last reset
         readCardData(name);
      }

      ScriptException titleFailure = runViewDynamicValues(name, assembly);

      if(titleFailure != null) {
         throw titleFailure;
      }
   }

   /**
    * Runs the view dynamic values of an assembly as {@link #executeViewDynamicValues} does.
    * @return the first failure of a rich title's values, or null; any other failure is thrown.
    */
   private ScriptException runViewDynamicValues(String name, VSAssembly assembly)
      throws Exception
   {
      List<DynamicValue> values = assembly.getViewDynamicValues(true);
      RichTitleAssemblyInfo host = RichTitleAssemblyInfo.of(assembly);

      if(isCard(assembly)) {
         // they ran with the data
         values = exclude(values, getCardDataValues(assembly));
      }

      if(host == null || host.isTitleEvaluatedWithData() || host.getRichTitle() == null) {
         executeViewDynamicValues(name, assembly, values);
         return null;
      }

      List<DynamicValue> titleValues = host.getTitleDynamicValues();
      executeViewDynamicValues(name, assembly, exclude(values, titleValues));
      ScriptException titleFailure = runTitleValues(name, titleValues);
      matchRichTitle(assembly, getRichTitle(assembly));
      return titleFailure;
   }

   private static List<DynamicValue> getCardDataValues(VSAssembly card) {
      return ((TextVSAssemblyInfo) card.getVSAssemblyInfo()).getKpiCard().getDataValues();
   }

   /**
    * @return false if the card has no data yet and a newer request reads it.
    */
   private boolean readCardData(String name) throws Exception {
      try {
         getData(name);
         return true;
      }
      catch(ChangeCancelledException ex) {
         LOG.debug("The data of the card {} is read by a newer request", name, ex);
         return false;
      }
   }

   private void executeViewDynamicValues(String name, VSAssembly assembly,
                                         List<DynamicValue> values)
      throws Exception
   {
      List<DynamicValue> cellValues = assembly.getVSAssemblyInfo().getCellFormatDynamicValues();

      if(cellValues.isEmpty()) {
         executeDynamicValues(name, values);
         return;
      }

      Set<DynamicValue> cells = Collections.newSetFromMap(new IdentityHashMap<>());
      cells.addAll(cellValues);
      List<DynamicValue> strict = new ArrayList<>();

      for(DynamicValue value : values) {
         if(!cells.contains(value)) {
            strict.add(value);
         }
      }

      for(DynamicValue value : cellValues) {
         try {
            executeDynamicValues(name, Collections.singletonList(value));
         }
         catch(ScriptException ex) {
            // a stopped script (timeout/cancel) is not a failed expression
            if(ScriptTimeoutGuard.isStop(ex)) {
               ScriptTimeoutGuard.rethrowStop(ex);
            }
         }
      }

      executeDynamicValues(name, strict);
   }

   /**
    * Tests the rules of a rich title's runs and cell boxes against their drivers, keeping each match.
    * Run it after the title's values are executed. Inside a match of the same assembly on this
    * thread it does nothing.
    * @param assembly the assembly the title belongs to.
    * @param rt the rich title, or null for none.
    */
   public void matchRichTitle(VSAssembly assembly, RichTitle rt) {
      RichTitle runtime = rt == null ? null : rt.runtimeTitle();

      if(runtime == null) {
         return;
      }

      if(!runtime.hasRules()) {
         // a script's rules may have matched before
         rt.clearMatches();
         return;
      }

      // a threshold reading the assembly's own data can get here again through getData()
      Set<String> matching = matchingTitles.get();
      String key = assembly.getAbsoluteName();

      if(!matching.add(key)) {
         return;
      }

      AssetQuerySandbox qbox = null;

      try {
         qbox = isCard(assembly) ? getCardRuleSandbox((TextVSAssembly) assembly) :
            getConditionAssetQuerySandbox(assembly.getViewsheet());
         RichTitleMatch.match(runtime, getAllVariables(), qbox);
         rt.takeRuntimeState(runtime);
      }
      finally {
         matching.remove(key);

         if(matching.isEmpty()) {
            matchingTitles.remove();
         }

         // a throwaway sandbox, release the contexts its expressions used
         if(qbox != null && qbox.peekScriptEnv() instanceof WorksheetScriptEnv env) {
            env.retire();
         }
      }
   }

   /**
    * Tells each run of a rich title that follows a series and hides when empty whether its
    * series is in the chart: a measure the chart binds, or a value in the chart's data. The
    * data is read only for a value, once, running the chart's query if needed. A failed read
    * or no data leaves such runs shown. Inside an update of the same chart on this thread it
    * does nothing.
    * @param assembly the chart the title belongs to.
    * @param rt the rich title, or null for none.
    */
   public void updateRichTitlePresence(VSAssembly assembly, RichTitle rt) {
      updateRichTitlePresence(assembly, rt, false);
   }

   /**
    * @param cached true to read only data already in the data map; on a miss a value run
    *               keeps its previous presence.
    */
   private void updateRichTitlePresence(VSAssembly assembly, RichTitle rt, boolean cached) {
      RichTitle runtime = rt == null ? null : rt.runtimeTitle();

      if(!RichTitlePresence.needsPresence(runtime) ||
         !(assembly instanceof ChartVSAssembly chart))
      {
         return;
      }

      Set<String> updating = presenceTitles.get();
      String key = assembly.getAbsoluteName();

      if(!updating.add(key)) {
         return;
      }

      try {
         VSChartInfo cinfo = chart.getVSChartInfo();
         DataSet data = null;
         boolean read = false;

         List<TitleRun> stored = rt.getRuns();
         List<TitleRun> runs = runtime.getRuns();

         for(int i = 0; i < runs.size() && i < stored.size(); i++) {
            TitleRun run = runs.get(i);

            if(!RichTitlePresence.needsPresence(run)) {
               continue;
            }

            SeriesKey series = run.getSeries();

            if(!series.isMeasure() && !read) {
               read = true;
               data = readPresenceData(assembly, key, cached);
            }

            // a cached read that missed knows nothing new
            if(cached && data == null && !series.isMeasure()) {
               continue;
            }

            // the stored run keeps it; its match may be newer than the runtime copy's
            stored.get(i).setSeriesPresent(RichTitlePresence.present(series, cinfo, data));
         }
      }
      finally {
         updating.remove(key);

         if(updating.isEmpty()) {
            presenceTitles.remove();
         }
      }
   }

   // true if a run, as scripts left it, reads its series' presence
   private static boolean needsPresence(RichTitle rt) {
      return rt != null && RichTitlePresence.needsPresence(rt.runtimeTitle());
   }

   /**
    * @return the chart's data set, or null when there is none or the read failed. A lost lock,
    *         a cancel and a stopped script are rethrown.
    */
   private DataSet readPresenceData(VSAssembly assembly, String key, boolean cached) {
      // the assembly's own box reads its local name without releasing its locks
      String name = assembly.getViewsheet() == vs ? assembly.getName() : key;

      try {
         Object data = cached ? getData(name, false, DataMap.NORMAL) : getData(name);
         return data instanceof DataSet set ? set : null;
      }
      catch(LockRestoreException | CancelledException ex) {
         throw ex;
      }
      catch(Exception ex) {
         ScriptTimeoutGuard.rethrowStop(ex);
         LOG.debug("Failed to read the data of {} for its title", key, ex);
         return null;
      }
   }

   // marks a chart's data fetch on this thread; false when it is already marked
   private static boolean markFetchingData(VSAssembly assembly) {
      Set<String> fetching = fetchingData.get();

      if(fetching == null) {
         fetching = new HashSet<>();
         fetchingData.set(fetching);
      }

      return fetching.add(assembly.getAbsoluteName());
   }

   private static void unmarkFetchingData(VSAssembly assembly) {
      Set<String> fetching = fetchingData.get();

      if(fetching != null) {
         fetching.remove(assembly.getAbsoluteName());

         if(fetching.isEmpty()) {
            fetchingData.remove();
         }
      }
   }

   // true while this thread prepares the assembly's data fetch
   private static boolean isFetchingData(VSAssembly assembly) {
      Set<String> fetching = fetchingData.get();
      return fetching != null && fetching.contains(assembly.getAbsoluteName());
   }

   /**
    * Execute the dynamic values.
    * @param name assembly name.
    * @param values dynamic values.
    */
   public void executeDynamicValues(String name, List<DynamicValue> values) throws Exception {
      executeDynamicValues(name, values, null);
   }

   /**
    * Execute the dynamic values.
    * @param name assembly name.
    * @param values dynamic values.
    */
   public void executeDynamicValues(String name, List<DynamicValue> values,
                                    Supplier<Object> supplier) throws Exception
   {
      // @by ankitmathur, Fix bug1430165386906, For a sub-Viewsheet, when the
      // dynamic values are reset, execute them in the correct ViewsheetSandbox
      // to ensure the correct scope is used for running scripts.
      int index = name.lastIndexOf('.');

      if(index >= 0) {
         ViewsheetSandbox childBox = getSandbox(name.substring(0, index));
         name = name.substring(index + 1);
         childBox.executeDynamicValues(name, values, supplier);
         return;
      }

      execDValues.set(Boolean.TRUE);

      try {
         for(DynamicValue dval : values) {
            if(dval != null) {
               try {
                  executeDynamicValue(dval, name, supplier);
               }
               catch(Exception ex) {
                  // a supplier's value is the caller's fallback, keep it
                  if(supplier == null) {
                     clearRichTitleValue(name, dval, ex);
                  }

                  throw ex;
               }
            }
         }
      }
      finally {
         execDValues.set(null);
      }
   }

   /**
    * Execute dynamic values as those of an assembly that isn't in the viewsheet, e.g. a card being
    * edited, whose scripts see the values of that assembly.
    */
   public void executeDynamicValues(TextVSAssembly draft, List<DynamicValue> values)
      throws Exception
   {
      for(DynamicValue value : values) {
         if(value != null) {
            executeCardValue(value, draft, true);
         }
      }
   }

   /**
    * Execute a value that the data of a KPI card depends on.
    * @param draft true if the card isn't in the viewsheet.
    */
   void executeCardValue(DynamicValue value, TextVSAssembly card, boolean draft) throws Exception {
      Boolean executing = execDValues.get();
      execDValues.set(Boolean.TRUE);

      try {
         if(draft) {
            executeDynamicValue(value, createScriptable(card), card.getName(), null);
         }
         else {
            executeDynamicValue(value, card.getName(), null);
         }
      }
      finally {
         // the values of another assembly may be running
         execDValues.set(executing);
      }
   }

   private VSAScriptable createScriptable(TextVSAssembly card) {
      TextVSAScriptable scriptable = new TextVSAScriptable(this) {
         @Override
         protected VSAssembly getVSAssembly(String assembly) {
            return card;
         }

         // not that of the open card
         @Override
         public Object getMember(String name) {
            KpiCardData data = ((TextVSAssemblyInfo) card.getVSAssemblyInfo()).getCardData();
            return "value".equals(name) ? data == null ? null : data.value() :
               super.getMember(name);
         }
      };
      scriptable.setAssembly(card.getName());
      // the other objects and the parameters
      scriptable.setParentScope(getScope().getVSAScriptable(ViewsheetScope.VIEWSHEET_SCRIPTABLE));
      return scriptable;
   }

   /**
    * Clear a failed value of the assembly's rich title or footer, so its run draws as missing, not
    * stale.
    * If the value read unavailable data, the data of a chart that the title may have loaded is
    * dropped too, so that the next read fails alike instead of drawing the chart without it. A
    * title of the view values leaves the data alone, which another read would only query again,
    * and so does a footer whose chart draws without the value.
    */
   private void clearRichTitleValue(String name, DynamicValue dval, Exception failure) {
      RichTitleAssemblyInfo host = vs == null ? null :
         RichTitleAssemblyInfo.of(vs.getAssembly(name));

      if(host != null) {
         RichTitle rt = host.getRichTitle();
         boolean title = rt != null && rt.getDynamicValues().stream().anyMatch(v -> v == dval);
         boolean footer = !title && host instanceof ChartVSAssemblyInfo chart &&
            chart.getFooterDynamicValues().stream().anyMatch(v -> v == dval);

         if(title || footer) {
            dval.setRValue(null);

            if(host.isTitleEvaluatedWithData() && isDataLost(failure) &&
               (title || isFailedByLostData()))
            {
               dmap.removeAll(name);
               dKeyMap.removeAll(name);
            }
         }
      }
   }

   /**
    * Execute a dynamic value.
    * @param dval the specified dynamic value.
    * @param name the specified assembly name.
    */
   void executeDynamicValue(DynamicValue dval, String name, Supplier<Object> supplier) throws Exception {
      VSAScriptable scriptable = getScope().getVSAScriptable(name);
      executeDynamicValue(dval, scriptable, name, supplier);
   }

   void executeDynamicValue(DynamicValue dval, VSAScriptable scriptable) throws Exception {
      executeDynamicValue(dval, scriptable, null, null);
   }

   /**
    * Execute a dynamic value.
    * @param dval the specified dynamic value.
    * @param scriptable the specified scriptable.
    */
   void executeDynamicValue(DynamicValue dval, VSAScriptable scriptable, String name,
                            Supplier<Object> supplier) throws Exception
   {
      if(disposed) {
         return;
      }

      Object data = null;
      String dvalue = dval.getDValue();
      // don't execute script if it's a normal column. (55655)
      boolean normalColumn = isNormalColumn(dvalue, scriptable, name) ||
         isSourceName(dvalue, scriptable, name);
      Matcher matcher = null;

      if(!normalColumn && VSUtil.isVariableValue(dvalue)) {
         data = executeVariableValue(dvalue);
      }
      else if(!normalColumn && dvalue != null && !VSUtil.isScriptValue(dvalue) &&
              // optimization, don't run RE match if not necessary.
         VSUtil.containsVariableFormula(dvalue) &&
         (matcher = VSUtil.matchVariableFormula(dvalue)).find())
      {
         Object rColumn = getVariableFormulaCol(dval, executeVariableValue(matcher.group(2)),
                                           matcher.group(1), matcher.group(3));
         data = matcher.group(1) + rColumn + matcher.group(3);
      }
      else if(!normalColumn && VSUtil.isScriptValue(dvalue)) {
         String script = dvalue.substring(1);

         try {
            data = getScope().execute(script, scriptable, false);
         }
         catch (Exception e) {
            if(supplier != null) {
               dval.setRValue(supplier.get());
            }

            throw e;
         }
      }
      else {
         data = dval.getRValue();
      }

      dval.setRValue(data);
   }

   /**
    * Get runtime value, return the RValue when executed value contains RValue.
    */
   private Object getVariableFormulaCol(DynamicValue dval, Object executed, String prefix,
                                        String suffix)
   {
      if(executed != null && executed.getClass().isArray()) {
         if(Array.getLength(executed) == 0) {
            return null;
         }
         else if(Array.getLength(executed) == 1) {
            return Array.get(executed, 0);
         }

         Object rvalue = dval.getRValue();

         if(rvalue == null) {
            return Array.get(executed, 0);
         }

         // the previous runtime value is prefix + value + suffix, strip the surrounding
         // text so it can be matched against the selected values (Bug #81110)
         if(rvalue instanceof String) {
            String str = (String) rvalue;

            if(str.length() >= prefix.length() + suffix.length() && str.startsWith(prefix) &&
               str.endsWith(suffix))
            {
               rvalue = str.substring(prefix.length(), str.length() - suffix.length());
            }
         }

         Object findValue = null;

         for(int i = 0; i < Array.getLength(executed); i++) {
            Object item = Array.get(executed, i);

            if(rvalue.equals(item) ||
               item != null && rvalue instanceof String && rvalue.equals(item.toString()))
            {
               findValue = Array.get(executed, i);
               break;
            }
         }

         if(findValue != null) {
            return findValue;
         }
         else {
            return Array.get(executed, 0);
         }
      }

      return executed;
   }

   public Object executeVariableValue(String dvalue) {
      Object data = null;
      String param = dvalue.substring(2, dvalue.length() - 1);
      param = param.replaceAll("\\.drillMember$", "");
      Assembly obj = vs.getAssembly(param);

      if (obj instanceof SelectionTreeVSAssembly) {
         SelectionTreeVSAssembly tree = (SelectionTreeVSAssembly) vs.getAssembly(param);

         return SelectionTreeVSAScriptable.getDrillData(tree, "autodrill");
      }
      else {
         if(obj instanceof InputVSAssembly) {
            InputVSAssembly assembly = (InputVSAssembly) obj;

            if(assembly instanceof SingleInputVSAssembly) {
               data = ((SingleInputVSAssembly) assembly).getSelectedDataObject();
            }
            else if(assembly instanceof CompositeInputVSAssembly) {
               Object[] objs =
                  ((CompositeInputVSAssembly) assembly).getSelectedObjects();

               if(objs == null || objs.length == 0) {
                  data = null;
               }
               else if(objs.length == 1) {
                  data = objs[0];
               }
               else {
                  data = objs;
               }
            }
         }
      }

      return data;
   }

   /**
    * Check if dvalue is a normal column.
    * @param dvalue the target dvalue.
    * @param scriptable the special vsascriptable.
    * @param name the vs assembly name.
    */
   private boolean isNormalColumn(String dvalue, VSAScriptable scriptable, String name) {
      if(dvalue == null || dvalue.isEmpty()) {
         return false;
      }

      String qualifieName = name + ":" + dvalue;

      // optimization
      if(isRuntime()) {
         Boolean rc = normalColumns.get(qualifieName);

         if(rc != null) {
            return rc;
         }
      }

      ColumnSelection cols = getColumnSelection(scriptable, name);
      boolean rc = cols != null && cols.getAttribute(dvalue) != null;
      normalColumns.put(qualifieName, rc);
      return rc;
   }

   private boolean isSourceName(String dvalue, VSAScriptable scriptable, String name) {
      String assemblyName = name;

      if(assemblyName == null && scriptable != null) {
         assemblyName = scriptable.getAssembly();
      }

      if(assemblyName == null) {
         return false;
      }

      Assembly assembly = vs.getAssembly(assemblyName);

      if(!(assembly instanceof BindableVSAssembly)) {
         return false;
      }

      return Tool.equals(((BindableVSAssembly) assembly).getTableName(), dvalue);
   }

   /**
    * @return columnselection of the vsassembly binding source.
    */
   private ColumnSelection getColumnSelection(VSAScriptable scriptable, String name) {
      String assemblyName = name;

      if(assemblyName == null && scriptable != null) {
         assemblyName = scriptable.getAssembly();
      }

      if(assemblyName == null) {
         return null;
      }

      Assembly assembly = vs.getAssembly(assemblyName);

      if(!(assembly instanceof BindableVSAssembly)) {
         return null;
      }

      Worksheet ws = vs.getBaseWorksheet();

      if(ws == null) {
         return null;
      }

      String table = ((BindableVSAssembly) assembly).getTableName();
      Assembly wsassembly = ws.getAssembly(table);

      if(wsassembly instanceof TableAssembly) {
         TableAssembly tassembly = (TableAssembly) wsassembly;
         return tassembly.getColumnSelection();
      }

      return null;
   }

   /**
    * Get the available variables, which could be used using $(aaa) in dynamic
    * value and highlight.
    */
   public VariableTable getInputValues() {
      VariableTable vars = new VariableTable();
      Assembly[] arr = vs.getAssemblies();

      for(int i = 0; i < arr.length; i++) {
         if(!(arr[i] instanceof InputVSAssembly)) {
            continue;
         }

         InputVSAssembly assembly = (InputVSAssembly) arr[i];
         Object data = null;

         if(assembly instanceof SingleInputVSAssembly) {
            data = ((SingleInputVSAssembly) assembly).getSelectedDataObject();
         }
         else if(assembly instanceof CompositeInputVSAssembly) {
            Object[] objs =
               ((CompositeInputVSAssembly) assembly).getSelectedObjects();

            if(objs == null || objs.length == 0) {
               data = null;
            }
            else if(objs.length == 1) {
               data = objs[0];
            }
            else {
               data = objs;
            }
         }

         vars.put(assembly.getName(), data);
      }

      return vars;
   }

   /**
    * Get all available variables for highlight.
    */
   public VariableTable getAllVariables() {
      VariableTable vars = new VariableTable();
      VariableTable comVars = getVariableTable();
      VariableTable inputVars = getInputValues();

      if(comVars != null) {
         Enumeration<String> e = comVars.keys();

         while(e.hasMoreElements()) {
            String name = e.nextElement();

            try {
               vars.put(name, comVars.get(name));
               vars.setAsIs(name, comVars.isAsIs(name));
            }
            catch(Exception ex) {
               LOG.warn("Failed to copy variable: " + name, ex);
            }
         }
      }

      Enumeration<String> e = inputVars.keys();

      while(e.hasMoreElements()) {
         String name = e.nextElement();

         try {
            vars.put(name, inputVars.get(name));
            vars.setAsIs(name, inputVars.isAsIs(name));
         }
         catch(Exception ex) {
            LOG.warn("Failed to copy input value: " + name, ex);
         }
      }

      return vars;
   }

   /**
    * Mark {@code name} as an assembly a query is currently using that lives only in that query's
    * private viewsheet (see {@link #createTemporaryBox(Viewsheet)}). Such a name is legitimately
    * absent from this sandbox's {@code vs} while the query runs, so {@link #shrink()} must not
    * prune and cancel its {@code QueryManager}. Always pair with
    * {@link #endTempAssembly(String)} in a finally -- a name left registered is never pruned.
    */
   void beginTempAssembly(String name) {
      if(name != null) {
         activeTempAssemblies.merge(name, 1, Integer::sum);
      }
   }

   /** Whether {@code name} currently has an outstanding registration. */
   boolean isTempAssemblyActive(String name) {
      return name != null && activeTempAssemblies.containsKey(name);
   }

   /** Undo {@link #beginTempAssembly(String)}, making the name prunable again. */
   void endTempAssembly(String name) {
      if(name == null) {
         return;
      }

      // a count, not a flag: if two invocations ever register the same name, the first to finish
      // must not drop the guard while the second is still running
      activeTempAssemblies.computeIfPresent(name, (k, count) -> count <= 1 ? null : count - 1);
   }

   /**
    * Remove cached data that is no longer needed by the sheet.
    */
   public void shrink() {
      for(String name : readTimes.keys()) {
         if(!vs.containsAssembly(name)) {
            readTimes.removeAll(name);
         }
      }

      for(String name : dmap.keys()) {
         if(!vs.containsAssembly(name)) {
            dmap.removeAll(name);
            dKeyMap.removeAll(name);
            tmap.remove(name);
         }
      }

      List<String> list = new ArrayList<>(qmgrs.keySet());

      for(String name : list) {
         // an assembly that lives only in an in-flight query's private viewsheet is legitimately
         // absent from this sandbox's vs; pruning would cancel that query mid-flight
         if(activeTempAssemblies.containsKey(name)) {
            continue;
         }

         if(!vs.containsAssembly(name)) {
            QueryManager qmgr = qmgrs.remove(name);

            if(qmgr != null) {
               qmgr.cancel();
            }
         }
      }

      list = new ArrayList<>(vset);

      for(String name : list) {
         if(!vs.containsAssembly(name)) {
            vset.remove(name);
         }
      }

      list = new ArrayList<>(images.keySet());

      for(String name : list) {
         if(!vs.containsAssembly(name)) {
            images.remove(name);
         }
      }

      list = new ArrayList<>(painters.keySet());

      for(String name : list) {
         if(!vs.containsAssembly(name)) {
            painters.remove(name);
         }
      }

      list = new ArrayList<>(pairs.keySet());

      for(String name : list) {
         if(!vs.containsAssembly(name)) {
            clearGraph(name);
         }
      }

      list = new ArrayList<>(bmap.keySet());

      for(String name : list) {
         Viewsheet embedded = (Viewsheet) vs.getAssembly(name);

         if(embedded == null) {
            ViewsheetSandbox box = bmap.remove(name);
            box.dispose();
         }
         else {
            ViewsheetSandbox box = bmap.get(name);
            box.setViewsheet(embedded, true);
         }
      }

      metarep.shrink();
   }

   /**
    * Get the assembly painter.
    * @param name the specified assembly name.
    * @param width the specified image width.
    * @param height the specified image height.
    * @return the assembly painter if any, <tt>null</tt> otherwise.
    */
   public Painter getPainter(String name, int width, int height)
      throws Exception
   {
      int index = name.lastIndexOf('.');

      if(index >= 0) {
         ViewsheetSandbox box = getSandbox(name.substring(0, index));
         name = name.substring(index + 1);
         return box.getPainter(name, width, height);
      }

      if(disposed) {
         return null;
      }

      synchronized(painters) {
         if(painters.get(name) == null) {
            paintAssembly(name, width, height, 0);
         }

         return painters.get(name);
      }
   }

   /**
    * Get the graph pair for the specified chart.
    * @param name the specified chart name.
    * @return the graph pair if any, <tt>null</tt> otherwise.
    */
   public VGraphPair getVGraphPair(String name) throws Exception {
      return getVGraphPair(name, true, null);
   }

   /**
    * Get the graph pair for the specified chart.
    * @param name the specified chart name.
    * @param ignoreSize don't create new graph pair when only size is differnent with
    *                   the exist graphpair if ignoreSize is true.
    * @return the graph pair if any, <tt>null</tt> otherwise.
    */
   public VGraphPair getVGraphPair(String name, boolean ignoreSize) throws Exception {
      return getVGraphPair(name, true, null, false, 1, false, ignoreSize);
   }

   /**
    * Get the graph pair for the specified chart.
    * @param name the specified chart name.
    * @param init <tt>true</tt> if need to init the pair.
    * @return the graph pair if any, <tt>null</tt> otherwise.
    */
   public VGraphPair getVGraphPair(String name, boolean init, Dimension maxsize) throws Exception {
      return getVGraphPair(name, init, maxsize, false, 1);
   }

   /**
    * Get the graph pair for the specified chart.
    * @param name the specified chart name.
    * @param init <tt>true</tt> if need to init the pair.
    * @param export if is generated to export chart.
    * @return the graph pair if any, <tt>null</tt> otherwise.
    */
   public VGraphPair getVGraphPair(String name, boolean init, Dimension maxsize,
                                   boolean export, double scaleFont)
      throws Exception
   {
      return getVGraphPair(name, init, maxsize, export, scaleFont, false);
   }

   /**
    * Get the graph pair for the specified chart.
    * @param name the specified chart name.
    * @param init <tt>true</tt> if need to init the pair.
    * @param export if is generated to export chart.
    * @param forceExpand whether get graphPair for report chart from vs chart.
    * @return the graph pair if any, <tt>null</tt> otherwise.
    */
   public VGraphPair getVGraphPair(String name, boolean init, Dimension maxsize,
                                   boolean export, double scaleFont, boolean forceExpand)
      throws Exception
   {
      return getVGraphPair(name, init, maxsize, export, scaleFont, forceExpand, false);
   }

   /**
    * Get the graph pair for the specified chart.
    * @param name the specified chart name.
    * @param init <tt>true</tt> if need to init the pair.
    * @param export if is generated to export chart.
    * @param forceExpand whether get graphPair for report chart from vs chart.
    * @return the graph pair if any, <tt>null</tt> otherwise.
    */
   public VGraphPair getVGraphPair(String name, boolean init, Dimension maxsize,
                                   boolean export, double scaleFont, boolean forceExpand, boolean ignoreSize)
      throws Exception
   {
      int index = name.lastIndexOf('.');

      if(index >= 0) {
         ViewsheetSandbox box = getSandbox(name.substring(0, index));
         name = name.substring(index + 1);

         if(disposed || box == null) {
            return null;
         }

         // Release outer sandbox locks during sub-sandbox graph computation to prevent blocking
         // background threads (e.g. TableMetaDataRepository.shrink) that need a read lock.
         // The outer sandbox's state is not mutated during a sub-sandbox graph fetch, so it
         // is safe to release outer locks here. This mirrors the pattern in doExecuteData(). (74129)
         try {
            unlockAll();
            return box.getVGraphPair(name, init, maxsize, export, scaleFont, forceExpand, ignoreSize);
         }
         finally {
            restoreLocks();
         }
      }

      if(disposed) {
         return null;
      }

      // This is only used to export program.
      if(export) {
         VGraphPair pair = new VGraphPair();
         pair.initGraph(this, name, maxsize, true, scaleFont, forceExpand);

         return pair;
      }

      VGraphPair pair = null;
      VGraphPair opair = null;
      boolean needInit = false;
      ReentrantLock graphLock = graphLocks.computeIfAbsent(name, k -> new ReentrantLock());

      // VGraphPair.init() modifies assembly info and is not thread safe
      try {
         graphLock.lock();
         pair = pairs.get(name);

         // commented out to fix bug1407424376930
         // if(!init) {
         //    return pair;
         // }

         if(pair != null) {
            Dimension nsize = null;
            ChartInfo ninfo = null;

            try {
               ChartVSAssembly chart = (ChartVSAssembly) vs.getAssembly(name);
               nsize = VSUtil.getContentSize(chart, maxsize);
               ninfo = chart.getVSChartInfo();
            }
            // if vs is being reset, pair hsould be recreated
            catch(Exception ex) {
               nsize = null;
            }

            Dimension osize = pair.getContentSize();
            ChartInfo oinfo = pair.getChartInfo();

            if(!ignoreSize && (nsize == null || !nsize.equals(osize)) ||
               oinfo != null && !Tool.equalsContent(oinfo, ninfo))
            {
               opair = pair;
               pairs.remove(name);
               pair = new VGraphPair();

               if(vmode != Viewsheet.SHEET_DESIGN_MODE) {
                  opair.cancel();
               }

               needInit = true;
               pairs.put(name, pair);
            }
         }

         Principal principal = ThreadContext.getContextPrincipal();
         XPrincipal xprincipal = principal == null ? null : (XPrincipal) principal;

         // a pair whose init failed holds no graph, build a new one instead of returning it
         // (its init thread may not have removed it yet). (78220)
         if(pair == null || !pair.isCompleted() && pair.isCancelled() || pair.isFailed() ||
            // a pair that finished building from data a sibling query's cancel may have cut
            // short (#78033, Mechanism A/B) is never a trustworthy reusable result -- rebuild
            // it on this call instead of reusing a possibly-empty graph until the chart's next,
            // unrelated data change clears it.
            pair.isCompleted() && pair.isDataCut() ||
            // init to throw CheckMissingMVEvent to make sure client display progress bar to
            // wait for mv insteadof always loading becauseof an empty graph.
            init && MVManager.getManager().isPending(getAssetEntry(), xprincipal))
         {
            pair = new VGraphPair();
            needInit = true;
            pairs.put(name, pair);
         }
      }
      catch(MessageException | ConfirmException e) {
         throw e;
      }
      // when editing a chart, we should return the previous chart info if
      // the chart fails because of something user changed (e.g. wrong expression
      // dynamic field)
      catch(Exception ex) {
         LOG.error("Failed to generate chart", ex);
         pair = opair;
         opair = null;
      }
      finally {
         // set size before unlocking so the getContentSize() in previous block can get the
         // correct size and avoid initGraph again.
         if(pair != null) {
            pair.initSize(this, name, maxsize, false);
         }

         graphLock.unlock();

         if(pair != null) {
            if(needInit) {
               try {
                  pair.initGraph(this, name, maxsize, false, scaleFont);
               }
               catch(Exception ex) {
                  // ignore exception if cancelled so we can check for cancelled status
                  // instead of causing an error in VSChartAreasController. (51339)
                  if(!pair.isCancelled()) {
                     // don't keep the failed pair, or every later request would get its
                     // empty graph ("No data") after the cause is gone. Only remove this
                     // pair, not a newer one another request has put. (78220)
                     graphLock.lock();

                     try {
                        pairs.remove(name, pair);
                     }
                     finally {
                        graphLock.unlock();
                     }

                     throw ex;
                  }
               }
            }
            else if(init || !pair.isCompleted()) {
               // wait for pair to finish initialization, otherwise it may not be usable
               // after returned.
               // unlock all locks to prevent deadlock since initGraph() will call getData()
               // which calls lockWrite.
               try {
                  thisLock.unlockAll();
                  pair.waitInit();
               }
               finally {
                  thisLock.restoreLocks();
               }

               // the init this request waited for failed: report its failure instead of
               // returning the empty pair. A request that doesn't need the graph (init is
               // false, e.g. an image tile) gets the pair and treats it as not plotted. (78220)
               if(init && pair.isFailed() && !pair.isCancelled()) {
                  rethrowGraphFailure(pair.getFailure());
               }
            }
         }

         if(vmode == Viewsheet.SHEET_DESIGN_MODE && opair != null) {
            opair.cancel();
         }
      }

      // a pair this very call just finished building (or found already built) from data that
      // was itself flagged as possibly cut short by a sibling query's cancel (#78033, Mechanism
      // A/B) must not be handed back as-is -- that is the exact "no data" pair the reused-
      // completed-pair sink would otherwise leave permanently stuck if no later, unrelated change
      // ever reaches this chart again. Rebuild once more now, mirroring the existing
      // cancelled-before-completing retry just below.
      if(!pair.isCompleted() && pair.isCancelled() ||
         pair.isCompleted() && pair.isDataCut())
      {
         return getVGraphPair(name, init, maxsize, export, scaleFont);
      }

      return pair;
   }

   /**
    * Rethrow the failure of a graph pair init that another request ran.
    */
   private static void rethrowGraphFailure(Throwable failure) throws Exception {
      if(failure instanceof Exception ex) {
         throw ex;
      }

      if(failure instanceof Error err) {
         throw err;
      }

      throw new Exception(failure);
   }

   /**
    * Get the assembly image.
    * @param name the specified assembly name.
    * @param width the specified image width.
    * @param height the specified image height.
    * @param outer the area outside (top, left, bottom, and right) of the
    * assembly area to draw. This is used for panning image of map.
    * @return the assembly image if any, <tt>null</tt> otherwise.
    */
   public Image getImage(String name, int width, int height, int outer) throws Exception {
      int index = name.lastIndexOf('.');

      if(index >= 0) {
         ViewsheetSandbox box = getSandbox(name.substring(0, index));
         name = name.substring(index + 1);
         return box.getImage(name, width, height, outer);
      }

      if(disposed) {
         return null;
      }

      if(outer > 0) {
         return paintAssembly(name, width, height, outer);
      }

      synchronized(images) {
         Image img = images.get(name);

         if(img == null || img.getWidth(null) != width || img.getHeight(null) != height) {
            paintAssembly(name, width, height, 0);
         }

         return images.get(name);
      }
   }

   /**
    * Paint assembly.
    * @param width the specified image width.
    * @param height the specified image height.
    * @param outer the area outside (top, left, bottom, and right) of the
    * assembly area to draw. This is used for panning image of map.
    * @param name the specified assembly name.
    */
   private Image paintAssembly(String name, int width, int height, int outer) throws Exception {
      VSAssembly assembly = vs.getAssembly(name);
      VSAssemblyInfo info = assembly.getVSAssemblyInfo();
      Object data = !(assembly instanceof TableDataVSAssembly) ?
         getData(name) : getVSTableLens(name, false);
      int outerw = outer * width / Math.max(width, height);
      int outerh = outer * height / Math.max(width, height);
      // add the outer area on left and right, top and bottom
      Image img = Tool.createImage(width + 2 * outerw, height + 2*outerh, true);
      Painter painter = null;
      VSCompositeFormat fmt = info.getFormat();
      Color bg = fmt == null ? null : fmt.getBackground();
      Color fg = (fmt == null || fmt.getForeground() == null) ? Color.black :
         fmt.getForeground();
      Graphics2D g = (Graphics2D) img.getGraphics();

      if(SreeEnv.getProperty("image.antialias").
         equalsIgnoreCase("true"))
      {
         if(bg != null) {
            RenderingHints hints = new RenderingHints(null);
            hints.put(RenderingHints.KEY_ANTIALIASING,
                      RenderingHints.VALUE_ANTIALIAS_ON);
            hints.put(RenderingHints.KEY_TEXT_ANTIALIASING,
                      RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            hints.put(RenderingHints.KEY_DITHERING,
                      RenderingHints.VALUE_DITHER_ENABLE);
            g.setRenderingHints(hints);
         }
      }

      if(bg != null) {
         g.setColor(bg);
         g.fillRect(0, 0, width + 2 * outerw, height + 2 * outerh);
      }

      g.setColor(fg);

      if(fmt != null && fmt.getFont() != null) {
         g.setFont(fmt.getFont());
      }

      g.dispose();

      if(outer == 0) {
         painters.put(name, painter);
         images.put(name, img);
      }

      return img;
   }

   /**
    * Set whether to ignore filtering.
    */
   public void setIgnoreFiltering(boolean ifiltering) {
      if(this.ifiltering == ifiltering) {
         return;
      }

      this.ifiltering = ifiltering;

      for(ViewsheetSandbox box : bmap.values()) {
         box.setIgnoreFiltering(ifiltering);
      }

      if(wbox != null) {
         wbox.setIgnoreFiltering(ifiltering);
      }
   }

   /**
    * Check if is ignoring filtering.
    */
   public boolean isIgnoreFiltering() {
      return ifiltering;
   }

   /**
    * Get the brushing chart.
    * @param vname the name of the specified viewsheet asssembly to apply brush
    * selection.
    */
   public ChartVSAssembly getBrushingChart(String vname) {
      Assembly assembly = vs.getAssembly(vname);

      if(!(assembly instanceof DataVSAssembly) &&
         !(assembly instanceof OutputVSAssembly))
      {
         return null;
      }

      BindableVSAssembly vassembly = (BindableVSAssembly) assembly;
      String tname = vassembly.getTableName();

      if(tname == null || tname.length() == 0) {
         return null;
      }

      Assembly[] arr = vs.getAssemblies();

      for(int i = 0; i < arr.length; i++) {
         if(!(arr[i] instanceof ChartVSAssembly)) {
            continue;
         }

         ChartVSAssembly chart = (ChartVSAssembly) arr[i];

         if(WizardRecommenderUtil.isTempDataAssembly(chart.getName()) ||
            !tname.equals(chart.getTableName()))
         {
            continue;
         }

         VSSelection selection = chart.getBrushSelection();

         // no selection?
         if(selection == null || selection.isEmpty()) {
            continue;
         }

         // the source chart contains brush selection?
         if(chart.getName().equals(vname)) {
            return null;
         }

         return chart;
      }

      return null;
   }

   /**
    * Check if the user agent is Safari on iOS.
    */
   public void setSafariOniOS(boolean isSafariOniOS) {
      this.isSafariOniOS = isSafariOniOS;
   }

   /**
    * Get table data.
    * @param name the specified table data assembly name.
    */
   public TableLens getTableData(String name) throws Exception {
      return getTableData(name, DataMap.NORMAL);
   }

   /**
    * Get table data.
    * @param name the specified table data assembly name.
    * @param type data type.
    */
   private TableLens getTableData(String name, int type) throws Exception {
      boolean vsAssemblyBinding = VSUtil.isVSAssemblyBinding(name);

      if(vsAssemblyBinding) {
         name = VSUtil.getVSAssemblyBinding(name);

         Viewsheet viewsheet = getViewsheet();

         if(viewsheet != null && !Tool.isEmptyString(viewsheet.getAbsoluteName())) {
            String vsName = viewsheet.getAbsoluteName();
            Viewsheet mainViewsheet = getMainViewsheet(viewsheet);

            if(mainViewsheet.getAssembly(vsName + "." + name) != null) {
               name = vsName + "." + name;
            }
         }
      }

      TableLens lens = getFormTableLens(name);

      if(lens == null) {
         Object data = getData(name, true, type);

         if(data instanceof TableLens) {
            lens = (TableLens) data;
         }
         else if(data instanceof VSDataSet) {
            lens = ((VSDataSet) data).getTable();
         }
      }

      // the data may come from the data map, so its own reads don't tell
      DataReadTime.add(getReadTime(name, type));

      if(vsAssemblyBinding && lens != null) {
         lens = new DataWrapperTableLens(lens);
      }

      return lens;
   }

   private Viewsheet getMainViewsheet(Viewsheet viewsheet) {
      while(viewsheet != null) {
         Viewsheet parent = viewsheet.getViewsheet();

         if(parent == null) {
            return viewsheet;
         }

         viewsheet = parent;
      }

      return null;
   }

   /**
    * Get FormTableLens.
    * @param name the specified table data assembly name.
    */
   public FormTableLens getFormTableLens(String name) throws Exception {
      int index = name.lastIndexOf('.');

      if(index >= 0) {
         ViewsheetSandbox box = getSandbox(name.substring(0, index));
         name = name.substring(index + 1);

         if(box == null) {
            return null;
         }

         return box.getFormTableLens(name);
      }

      if(disposed) {
         return null;
      }

      VSAssembly assembly = vs.getAssembly(name);

      if(!isRuntime() || !(assembly instanceof TableVSAssembly)) {
         return null;
      }

      TableVSAssembly tv = (TableVSAssembly) assembly;
      TableVSAssemblyInfo info = (TableVSAssemblyInfo) tv.getInfo();

      if(!info.isForm()) {
         return null;
      }

      FormTableLens flens = fmap.get(name);

      // the fetch runs without the sandbox locks (#74001), so other threads may build the same
      // form table at the same time, e.g. a table load and a script. The first one built is
      // kept and returned to all of them, edits are only made on the cached one (#78398)
      for(int attempt = 1; flens == null; attempt++) {
         long gen = fgens.getOrDefault(name, 0L);
         ColumnSelection cols = getFormColumnSelection(info);
         FormTableLens nlens = new FormTableLens(getFormData(name));
         nlens.setEdit(info.isEdit());
         nlens.setColumnSelection(cols);
         // one built from the data before a reset is dropped and built again, a bounded number
         // of times, the last one is cached as the newest data there is
         boolean last = attempt >= MAX_FORM_RESET_ATTEMPTS;
         flens = fmap.compute(name, (key, cached) -> cached != null ? cached :
            last || fgens.getOrDefault(key, 0L) == gen ? nlens : null);

         if(flens == null) {
            LOG.debug("Form table {} reset while it was built, build it again", name);
         }
      }

      return flens;
   }

   /**
    * Get the column selection of a form table with every column a FormRef. A selection that
    * isn't converted yet is converted on a copy that replaces it, the shared selection is never
    * cleared, other threads may be reading it (#78398).
    */
   private static ColumnSelection getFormColumnSelection(TableVSAssemblyInfo info) {
      synchronized(info) {
         ColumnSelection cols = info.getColumnSelection();
         // a copy, the selection may be changed while it's read, e.g. by a query
         ColumnSelection fcols = cols.clone(true);
         boolean converted = true;

         for(int i = 0; i < fcols.getAttributeCount(); i++) {
            DataRef ref = fcols.getAttribute(i);

            if(ref != null && !(ref instanceof FormRef)) {
               converted = false;
               break;
            }
         }

         if(converted) {
            return cols;
         }

         ColumnSelection ncols = fcols.clone();
         fcols.clear();

         for(int i = 0; i < ncols.getAttributeCount(); i++) {
            DataRef ref = ncols.getAttribute(i);

            if(ref != null) {
               fcols.addAttribute(i, FormRef.toFormRef(ref));
            }
         }

         info.setColumnSelection(fcols);
         return fcols;
      }
   }

   /**
    * Get the FormTableLens of a form table if it was built, without building it. Edits are
    * only made on the built one, so a form table without it has no edits (#78244).
    * @param name the specified table data assembly name.
    * @return the FormTableLens, or <tt>null</tt> if it isn't built.
    */
   public FormTableLens getCachedFormTableLens(String name) {
      int index = name.lastIndexOf('.');

      if(index >= 0) {
         ViewsheetSandbox box = getSandbox(name.substring(0, index));
         return box == null ? null : box.getCachedFormTableLens(name.substring(index + 1));
      }

      VSAssembly assembly = disposed ? null : vs.getAssembly(name);

      // the same checks as getFormTableLens(), e.g. a script may make a built table no form
      if(!isRuntime() || !(assembly instanceof TableVSAssembly) ||
         !((TableVSAssemblyInfo) assembly.getInfo()).isForm())
      {
         return null;
      }

      return fmap.get(name);
   }

   /**
    * Get the fully loaded data of a form table. The data is a lazy table, and a cancel of the
    * assembly's query manager after it is returned and before it is read, e.g. by a selection's
    * change or a newer query of the table, cuts it short: it keeps only the rows read before the
    * cancel and a negative row count. Such data is never made the form data, the table is
    * fetched again, a bounded number of times like executeDataAfterChangeCancel() (#78244).
    * A cancel by the user, a drill or a dispose is thrown as is.
    */
   private TableLens getFormData(String name) throws Exception {
      QueryManager qmgr = getQueryManager(name);
      Boolean qcancel = VSAQuery.Q_CANCEL.get();

      try {
         for(int attempt = 1; ; attempt++) {
            long[] counts = qmgr.getCancelCounts();
            TableLens data = (TableLens) getData(name);

            if(data == null) {
               return null;
            }

            try {
               data.moreRows(Integer.MAX_VALUE);
            }
            catch(TableLoadException ex) {
               // a reader that must not use partial rows is told that another reader of the
               // shared cached table cancelled it (#78200), the table is cut like the others.
               // A load failure is thrown as is (#77901)
               if(AssetDataCache.getLoadException(data) != null ||
                  !AssetDataCache.isCancelled(data))
               {
                  throw ex;
               }
            }

            // a table with a load failure also reads as cancelled, it's kept with the rows that
            // loaded and its warning, running its query again would not help (#77901)
            if(data.getRowCount() >= 0 && (!AssetDataCache.isCancelled(data) ||
               AssetDataCache.getLoadException(data) != null))
            {
               return data;
            }

            if(disposed || qmgr.getCancelCount() != counts[0] &&
               !qmgr.isCancelledForNewerOnly(counts))
            {
               throw new CancelledException("Form data of " + name + " cancelled");
            }

            if(attempt >= MAX_CHANGE_CANCEL_ATTEMPTS) {
               LOG.warn("Form data of {} cancelled {} times in a row, not fetched again",
                        name, attempt);
               CoreTool.addUserWarning(Catalog.getCatalog().getString(
                  "viewer.viewsheet.data.cancelledByChanges", name));
               throw new ChangeCancelledException(
                  new CancelledException("Form data of " + name + " cancelled"));
            }

            LOG.debug("Form data of {} cut short by a cancel, fetch it again", name);

            // a cut table that was cached is fetched again by getData() if it reads as
            // cancelled, drop one that doesn't so the next getData() doesn't return it again
            if(dmap.get(name, DataMap.NORMAL) == data) {
               dmap.remove(name, DataMap.NORMAL);
            }

            // fetching it again leaves the other queries of the assembly alone, e.g. another
            // thread's fetch of this form table, so the two can't keep cancelling each other
            VSAQuery.Q_CANCEL.set(Boolean.FALSE);
         }
      }
      finally {
         if(qcancel == null) {
            VSAQuery.Q_CANCEL.remove();
         }
         else {
            VSAQuery.Q_CANCEL.set(qcancel);
         }
      }
   }

   /**
    * Get sorted VSTablelens.
    * @param name the specified table data assembly name.
    * @param ref the sort ref.
    */
   public void sortFormTableLens(String name, SortRef ref) throws Exception {
      int index = name.lastIndexOf('.');

      if(index >= 0) {
         ViewsheetSandbox box = getSandbox(name.substring(0, index));
         name = name.substring(index + 1);
         box.sortFormTableLens(name, ref);
         return;
      }

      VSAssembly assembly = vs.getAssembly(name);

      if(!isRuntime() || !(assembly instanceof TableVSAssembly)) {
         return;
      }

      TableVSAssembly tv = (TableVSAssembly) assembly;
      ColumnSelection cols = tv.getVisibleColumns();
      int col = cols.indexOfAttribute(ref);
      int order = ref.getOrder();
      FormTableLens flens = getFormTableLens(name);

      flens.sort(col, order);
   }

   /**
    * Execute data of Combobox ColumnOption.
    * @param name the name of table assembly.
    * @param index the index of the column selection in table info.
    */
   private ListData getColumnOptionData(String name, int index, int type)
      throws Exception
   {
      TableVSAssembly assembly = (TableVSAssembly) vs.getAssembly(name);
      ColumnSelection cols = ((TableVSAssemblyInfo)
         assembly.getVSAssemblyInfo()).getColumnSelection();
      ComboBoxColumnOption option =
         (ComboBoxColumnOption) ((FormRef) cols.getAttribute(index)).getOption();
      TableVSAQuery query = new TableVSAQuery(this, name,
         (type & DataMap.DETAIL) != 0, option);

      return query.getFormListData();
   }

   /**
    * Add Event to ViewsheetScope
    * @param event event to be attached to Viewsheet Scope
    */
   public void attachScriptEvent(ScriptEvent event) {
      getScope().addVariable("event" , event);
   }

   /**
    * Remove Event from ViewsheetScope
    */
   public void detachScriptEvent() {
      getScope().removeVariable("event");
   }

   /**
    * Change the table so only the columns are visible to avoid loading
    * unnecessary columns. Used to build the selection metadata table.
    */
   static TableAssembly prepareMetaDataTable(TableAssembly table, String[] columns,
                                             List<AggregateRef> aggrs)
   {
      // only optimize the plain table except crosstab, rotated table, etc.
      if(!table.isPlain()) {
         table.setDistinct(true);
         return table;
      }

      Set<String> colset = new HashSet<>(Arrays.asList(columns));
      ColumnSelection csel = table.getColumnSelection().clone();
      AggregateInfo ainfo = new AggregateInfo();
      // resolve each header once with the same (fuzzy) lookup for both the groups and the
      // visibility, so a header in entity.attribute form (e.g. Customer.Customer:STATE) keeps
      // its resolved column (Customer:STATE) in the output
      List<DataRef> resolvedList = new ArrayList<>();

      for(String col : columns) {
         DataRef ref = csel.getAttribute(col, true);

         if(ref != null) {
            resolvedList.add(ref);
         }
      }

      Set<DataRef> resolved = Collections.newSetFromMap(new IdentityHashMap<>());
      resolved.addAll(resolvedList);

      if(aggrs.size() == 0) {
         table.setDistinct(true);
      }
      else {
         for(DataRef ref : resolvedList) {
            ainfo.addGroup(new GroupRef(ref));
         }
      }

      boolean isNotCube = !table.getName().contains(Assembly.CUBE_VS);

      for(int i = 0; i < csel.getAttributeCount(); i++) {
         ColumnRef column = (ColumnRef) csel.getAttribute(i);

         if(!column.isVisible()) {
            continue;
         }

         String alias = column.getAlias();

         if(alias == null) {
            alias = isNotCube || (column.getRefType() & DataRef.CUBE) == 0 ?
               column.getAttribute() : column.getName();
         }

         column.setVisible(colset.contains(alias) || resolved.contains(column));
      }

      for(AggregateRef aggr : aggrs) {
         DataRef ref = csel.getAttribute(aggr.getAttribute(), true);

         if(ref != null) {
            ExpressionRef exprRef = null;

            // use calc field as selection list measure (47844).
            if(ref instanceof CalculateRef) {
               exprRef = (ExpressionRef) ((CalculateRef) ref).getDataRef().clone();
               exprRef.setName(aggr.toString());
            }
            else {
               exprRef = new AliasDataRef(aggr.toString(), ref);
               exprRef.setRefType(ref.getRefType());
            }

            ColumnRef column = new ColumnRef(exprRef);

            if(!isNotCube && ref instanceof CalculateRef) {
               column = new ColumnRef((CalculateRef)ref.clone());
            }

            csel.addAttribute(column);
            ainfo.addAggregate(new AggregateRef(column, aggr.getFormula()));
            table.setProperty("richlist", "true");
         }
      }

      table.setAggregateInfo(ainfo);
      table.setAggregate(!ainfo.isEmpty());
      table.setColumnSelection(csel);
      VSAQuery.normalizeTable(table);

      return table;
   }

   /**
    * Table metadata repository.
    */
   private class TableMetaDataRepository implements ActionListener {
      /**
       * Create a table metadata repository.
       */
      public TableMetaDataRepository() {
         super();

         this.metamap = new ConcurrentHashMap<>();
      }

      /**
       * Reset the table metadata.
       * @param table the specified table.
       */
      public void resetTableMetaData(String table) {
         TableMetaDataKey key = getTableMetaDataKey(table);

         if(key != null) {
            TableMetaData metadata = metamap.remove(key);

            if(metadata != null) {
               metadata.dispose();
            }
         }
      }

      /**
       * Get the table metadata.
       * @param sname the name of the specified selection list/tree assembly.
       * @return the table metadata.
       */
      public TableMetaData getTableMetaData(String sname) throws Exception {
         Assembly assembly = vs.getAssembly(sname);

         if(!(assembly instanceof SelectionVSAssembly)) {
            return null;
         }

         SelectionVSAssembly sassembly = (SelectionVSAssembly) assembly;
         String tname = sassembly.getTableName();
         return getTableMetaDataFromTable(tname);
      }

      /**
       * @param tname the name of the specified table assembly.
       *
       * @return the table metadata.
       */
      public TableMetaData getTableMetaDataFromTable(String tname) throws Exception {
         if(tname == null) {
            return null;
         }

         lockWrite();

         try {
            TableMetaDataKey okey = getTableMetaDataKey(tname);
            TableMetaDataKey key = TableMetaDataKey.createKey(tname, vs, vmode);

            if(okey != null && !okey.equals(key)) {
               TableMetaData metadata = metamap.remove(okey);

               if(metadata != null) {
                  metadata.dispose();
               }
            }

            if(key == null) {
               return null;
            }

            TableMetaData metadata = metamap.get(key);

            if(metadata == null) {
               metadata = genTableMetaData(key);
               metamap.put(key, metadata);
            }

            return metadata;
         }
         finally {
            unlockWrite();
         }
      }

      /**
       * Clear the metadata repository.
       */
      public void clear() {
         List<TableMetaDataKey> keys = new ArrayList<>(metamap.keySet());

         for(TableMetaDataKey key : keys) {
            TableMetaData metadata = metamap.remove(key);

            if(metadata != null) {
               metadata.dispose();
            }
         }

         metamap.clear();
      }

      /**
       * Dispose this table metadata repository.
       */
      public void dispose() {
         Worksheet ws = getWorksheet();

         if(ws == null) {
            return;
         }

         clear();
      }

      /**
       * Shrink the table metadata.
       */
      public void shrink() {
         Worksheet ws = getWorksheet();

         if(ws == null) {
            return;
         }

         lockRead();

         try {
            List<TableMetaDataKey> keys = new ArrayList<>(metamap.keySet());

            for(TableMetaDataKey key : keys) {
               // Remove entries for tables that no longer exist in the worksheet.
               // Stale entries for tables that still exist (column/aggregate changes)
               // are self-healing: getTableMetaDataFromTable() calls createKey(), detects
               // any key mismatch, disposes the old TableMetaData entry (releasing its
               // resources), and inserts a fresh entry — so proactive eviction here is
               // unnecessary. The createKey() call also invokes appendCalcField() as a
               // side effect, which modifies shared table assembly state and causes
               // IndexOutOfBoundsException under concurrent load.
               if(ws.getAssembly(key.getTable()) == null) {
                  TableMetaData metadata = metamap.remove(key);

                  if(metadata != null) {
                     metadata.dispose();
                  }
               }
            }
         }
         finally {
            unlockRead();
         }
      }

      /**
       * Triggered when worksheet action performed.
       * @param evt the specified action event.
       */
      @Override
      public void actionPerformed(ActionEvent evt) {
         final DefaultDebouncer<String> debouncer = ConfigurationContext.getContext()
            .computeIfAbsent(DEBOUNCER_KEY, k -> new DefaultDebouncer<>());

         // this is triggered from ws action when ws is modified, at which point the
         // ws is locked. the shrink() method will call lockRead, which assumes it's
         // called before ws is locked. we run it in a separate thread to avoid deadlock
         final Principal principal = ThreadContext.getContextPrincipal();
         debouncer.debounce("shrink" + System.identityHashCode(ViewsheetSandbox.this), 5,
                            TimeUnit.SECONDS, () -> {
               ThreadPool.ContextRunnable runnable = new ThreadPool.AbstractContextRunnable() {
                  @Override
                  public void run() {
                     TableMetaDataRepository.this.shrink();
                  }
               };
               runnable.setPrincipal(principal);
               ThreadPool.addOnDemand(runnable);
            });
      }

      /**
       * Get the table meta data key.
       * @param table the specified table.
       */
      private TableMetaDataKey getTableMetaDataKey(String table) {
         for(TableMetaDataKey key : metamap.keySet()) {
            if(key.getTable().equals(table)) {
               return key;
            }
         }

         return null;
      }

      /**
       * Generate table metadata.
       * @param key the specified table metadata key.
       * @return the generated table metadata.
       */
      private TableMetaData genTableMetaData(TableMetaDataKey key) throws Exception {
         String tname = key.getTable();
         // default to use the top level sandbox
         this.wbox = getAssetQuerySandbox();
         wbox.setQueryManager(getQueryManager());
         MVManager mgr = MVManager.getManager();
         XPrincipal principal = (XPrincipal) user;
         RuntimeMV rmv = mgr.findRuntimeMV(entry, vs, "", tname, principal,
                                           ViewsheetSandbox.this, isRuntime());

         boolean mv = isMVEnabled() && rmv != null &&
            "true".equals(SreeEnv.getProperty("mv.table.metadata", "true"));

         if(mv) {
            MVTableMetaData metadata = new MVTableMetaData(tname, rmv, ViewsheetSandbox.this);

            if("true".equals(SreeEnv.getProperty("mv.debug"))) {
               LOG.debug("use mv table metadata for: {}", key);
            }

            return metadata;
         }

         return genRealtimeTableMetaData(key, rmv);
      }

      /**
       * Create a meta data with a fully loaded data set (without running MV for
       * every query).
       */
      private TableMetaData genRealtimeTableMetaData(TableMetaDataKey key, RuntimeMV rmv)
            throws Exception
      {
         String tname = key.getTable();
         final String[] columns = key.getHeaders();
         final List<AggregateRef> aggrs = key.getAggregates().stream()
            .filter((aggRef) -> (aggRef.getRefType() & DataRef.AGG_CALC) != DataRef.AGG_CALC).collect(Collectors.toList());
         String stname = VSAssembly.SELECTION + tname;
         int mode = isRuntime() ? AssetQuerySandbox.RUNTIME_MODE : AssetQuerySandbox.LIVE_MODE;
         MVManager mgr = MVManager.getManager();

         if("true".equals(SreeEnv.getProperty("mv.debug"))) {
            LOG.debug("Using realtime metadata for: {}", key);
         }

         // do not try mv
         Viewsheet vs = getViewsheet();
         Worksheet ws = vs.getBaseWorksheet();

         if(vs.isDirectSource()) {
            ws = new WorksheetWrapper(ws);
            VSUtil.shrinkTable(vs, ws);
         }

         TableAssembly table = (TableAssembly) ws.getAssembly(stname);
         table = (TableAssembly) table.clone();
         MVDef smv = null;
         boolean hasWSMV = false;

         if(isMVEnabled()) {
            smv = mgr.getSubMV(entry, tname, (XPrincipal) user, getParentVsIds());

            // @by larryl, not sure why we don't just use the regular MV
            // from findRuntimeMV. shouldn't be necessary
            if(smv != null) {
               RuntimeMV rmv2 = new RuntimeMV(entry, vs, "meta_" + tname, tname,
                                              null, false, smv.getLastUpdateTime(),
                                              smv.getParentVsIds());
               table.setRuntimeMV(rmv2);
            }
            // use the regular MV to run the query
            else if(rmv != null) {
               table.setRuntimeMV(rmv);
            }
            else {
               hasWSMV = WSMVTransformer.containsWSRuntimeMV(table);
            }
         }

         table = prepareMetaDataTable(table, columns, aggrs);
         boolean cubeTable = table instanceof CubeTableAssembly;

         if(cubeTable) {
            table.setProperty("noEmpty", "false");
         }

         try {
            if(smv != null || hasWSMV) {
               ws = table.getWorksheet();
               ws = (Worksheet) ws.clone();
               // we must add this table to its worksheet, otherwise when
               // transforming this table, we are transforming the table with
               // the same name in worksheet, not this table
               ws.addAssembly(table);
            }

            String name = key.getName();
            wbox.setTimeLimited(table.getName(), isTimeLimited(name));
            table.setProperty("assetName", getSheetName());

            if(vs.getViewsheetInfo().isMetadata() && mode == AssetQuerySandbox.LIVE_MODE) {
               mode = AssetQuerySandbox.DESIGN_MODE;
               table.setProperty("metadata", "true");
            }

            TableLens data = AssetDataCache.getCache().getData(rid, table, wbox, null, mode,
                                                    true, getTouchTimestamp(), queryMgr);
            final TableMetaData metadata;

            if(cubeTable) {
               metadata = new RealtimeCubeMetaData(tname);
            }
            else {
               RealtimeTableMetaData rmeta = new RealtimeTableMetaData(tname);
               rmeta.setCaseInsensitiveSelection(
                  smv == null && rmv == null && !hasWSMV && isSelectionFilteredInMemory(table));
               metadata = rmeta;
            }

            metadata.process(data, columns, aggrs);
            return metadata;
         }
         catch(ConfirmException ex) {
            throw ex;
         }
      }

      /**
       * Check if the selections on a table are certainly applied by the in memory condition
       * filter, which treats strings that differ only by case as equal. A table whose source
       * can be merged into one SQL may have the selection applied by the database, whose
       * collation decides which values are equal, so it is not treated as in memory (83527).
       * @param table the selection table, not changed.
       * @return <tt>true</tt> if the source of the table cannot be merged into SQL.
       */
      private boolean isSelectionFilteredInMemory(TableAssembly table) {
         try {
            TableAssembly ptable = (TableAssembly) table.clone();
            Worksheet pws = ptable.getWorksheet();

            // the sub tables of a composed table are found in the worksheet, so isolate the copy
            if(pws != null) {
               new WorksheetWrapper(pws, true).addAssembly(ptable);
            }

            VariableTable pvars = wbox.getVariableTable();
            AssetQuerySandbox pbox = new AssetQuerySandbox(ptable.getWorksheet(),
                                                           (XPrincipal) user, pvars);
            int pmode = isRuntime() ? AssetQuerySandbox.RUNTIME_MODE : AssetQuerySandbox.LIVE_MODE;
            AssetQuery probe =
               AssetQuery.createAssetQuery(ptable, pmode, pbox, false, 0L, false, false);
            return !probe.isSourceMergeable0();
         }
         catch(Exception ex) {
            LOG.warn("Failed to find if the selection of {} is applied in memory",
                      table.getName(), ex);
            return false;
         }
      }

      /**
       * Check if a table is the ancestor of another table.
       */
      private boolean isAncestor(Worksheet ws, String ancestor, String child, boolean root) {
         if(!root && ancestor.equals(child)) {
            return true;
         }

         TableAssembly ptable = ws == null ? null :
            (TableAssembly) ws.getAssembly(ancestor);

         if(!(ptable instanceof ComposedTableAssembly)) {
            return false;
         }

         ComposedTableAssembly table = (ComposedTableAssembly) ptable;
         TableAssembly[] arr = table.getTableAssemblies(false);

         for(int i = 0; arr != null && i < arr.length; i++) {
            if(isAncestor(ws, arr[i].getName(), child, false)) {
               return true;
            }
         }

         return false;
      }

      private final Map<TableMetaDataKey, TableMetaData> metamap;
      private AssetQuerySandbox wbox;
   }

   /**
    * Comparator to force changed selection list to be processed first.
    */
   private static final class SelectionComparator extends DependencyComparator {
      public SelectionComparator(Viewsheet viewsheet, Set<String> changed) {
         super(viewsheet, true);
         this.changed = changed == null ? new HashSet<>() : changed;
      }

      @Override
      public int compare(Object obja, Object objb) {
         if(obja == objb) {
            return 0;
         }

         if(!(obja instanceof SelectionVSAssembly) ||
            !(objb instanceof SelectionVSAssembly))
          {
            return super.compare(obja, objb);
         }

         SelectionVSAssembly sa = (SelectionVSAssembly) obja;
         SelectionVSAssembly sb = (SelectionVSAssembly) objb;

         final List<String> tableNamesA = sa.getTableNames();
         final List<String> tableNamesB = sb.getTableNames();

         if(tableNamesA.size() != tableNamesB.size()) {
            return -Integer.compare(tableNamesA.size(), tableNamesB.size());
         }

         if(!tableNamesA.equals(tableNamesB)) {
            return super.compare(obja, objb);
         }

         boolean ca = changed.contains(sa.getName());
         boolean cb = changed.contains(sb.getName());

         if(ca && !cb) {
            return -1;
         }
         else if(cb && !ca) {
            return 1;
         }

         return super.compare(obja, objb);
      }

      private final Set<String> changed;
   }

   /**
    * Get the condition/highlight condition execute query sandbox.
    */
   public AssetQuerySandbox getConditionAssetQuerySandbox(Viewsheet vs) {
      return initConditionSandbox(new AssetQuerySandbox(new Worksheet()), vs);
   }

   /**
    * Get the sandbox for the thresholds of a KPI card's rules, which read the card's own objects.
    */
   private AssetQuerySandbox getCardRuleSandbox(TextVSAssembly card) {
      return initConditionSandbox(new AssetQuerySandbox(new Worksheet()) {
         @Override
         public AssetQueryScope createAssetQueryScope() {
            AssetQueryScope scope = super.createAssetQueryScope();
            VSAScriptable own = vs.getAssembly(card.getName()) == card ?
               ViewsheetSandbox.this.getScope().getVSAScriptable(card.getName()) :
               createScriptable(card);

            if(own != null) {
               scope.putMember(KpiCardNames.CARD, own.getMember(KpiCardNames.CARD));
               scope.putMember(KpiCardNames.FIELD, own.getMember(KpiCardNames.FIELD));
            }

            // names an input that is called like one of the two
            if(!scope.hasMember("viewsheet")) {
               scope.putMember("viewsheet", ViewsheetSandbox.this.getScope());
            }

            return scope;
         }
      }, card.getViewsheet());
   }

   private AssetQuerySandbox initConditionSandbox(AssetQuerySandbox box, Viewsheet vs) {
      ViewsheetSandbox vbox = this;

      if(vs.isEmbedded()) {
         vbox = getSandbox(vs.getAbsoluteName());
      }

      box.setViewsheetSandbox(this);

      try {
         box.getVariableTable().addAll(vbox.getVariableTable());
      }
      catch(Exception ex) {
         LOG.warn("Failed to copy the variable table", ex);
      }

      return box;
   }

   /**
    * Check to see if a refresh event is currently being executing on the
    * enclosed viewsheet.
    * @return  <true>If the viewsheet is running a refresh event</true>
    * <false>otherwise</false>
    */
   public boolean isRefreshing() {
      return refreshing;
   }

   /**
    * Set whether a refresh event is occuring on the enclosed viewsheet.
    * @param refreshing The status of refreshing the viewsheet.
    */
   public void setRefreshing(boolean refreshing) {
      this.refreshing = refreshing;
   }

   /**
    * Check if selection association should be processed.
    */
   public boolean isAssociationEnabled() {
      ViewsheetInfo vinfo = vs.getViewsheetInfo();
      return vinfo.isAssociationEnabled();
   }

   /**
    * Set the export format, pdf, pptx, xlsx, if this is used for exporting.
    */
   public void setExportFormat(String fmt) {
      this.exportFormat = fmt;
      this.getScope().refreshRuntimeScriptable();
   }

   /**
    * Get the export format, only set during exporting of viewsheet.
    */
   public String getExportFormat() {
      return exportFormat;
   }

   public boolean isCancelled(long executionStart) {
      return executionStart < getCancelTimestamp();
   }

   /**
    * Acquire a write (exclusive) lock.
    *
    * <p>On a thread running a script this never blocks (see {@link #thisLock}): if the lock
    * is not available the thread proceeds without it.</p>
    */
   public void lockWrite() {
      // script (OutputVSAScriptable) may call getData, which would be triggered from
      // the Processor thread. The write lock may already be acquired by the current
      // thread (CoreLifecycleService.refreshViewsheet). we ignore the thread from the data
      // thread to avoid deadlock.
      if(!AssetDataCache.isProcessorThread()) {
         thisLock.lockWrite();
      }
   }

   /**
    * Release a write (exclusive) lock.
    */
   public void unlockWrite() {
      // see above
      if(!AssetDataCache.isProcessorThread()) {
         thisLock.unlockWrite();
      }
   }

   /**
    * Acquire a read (shared) lock.
    *
    * <p>On a thread running a script this never blocks (see {@link #thisLock}): if the lock
    * is not available the thread proceeds without it.</p>
    */
   public void lockRead() {
      // see above
      if(!AssetDataCache.isProcessorThread()) {
         thisLock.lockRead();
      }
   }

   /**
    * Get the number of sandbox lock acquisitions this thread has skipped so far, because it is
    * running a script and the lock was not available (see lockRead()), or because a failed
    * restoreLocks() recorded the locks it could not restore as skipped.
    */
   private long getSkippedLockCount() {
      return AssetDataCache.isProcessorThread() ? 0 : thisLock.getSkippedCount();
   }

   /**
    * Get the number of sandbox lock entries this thread has lost so far, because a
    * restoreLocks() failed (see UpgradableReadWriteLock.getLostCount()). A caller that takes
    * the outermost lock reads it before the lock and passes it to
    * {@link #checkLockNotLostSince(long)} after the unlock.
    */
   public long getLockLostCount() {
      return AssetDataCache.isProcessorThread() ? 0 : thisLock.getLostCount();
   }

   /**
    * Throw if this thread lost a sandbox lock entry since {@code lostCount} was read with
    * {@link #getLockLostCount()}: part of the caller's locked work ran without the lock, so
    * the caller must fail instead of reporting success, even if every exception on the way
    * was caught (77153). Call it after the unlock and the cleanup in the caller's finally.
    *
    * @throws LockRestoreException if a lock entry was lost.
    */
   public void checkLockNotLostSince(long lostCount) {
      long lost = getLockLostCount();

      if(lost != lostCount) {
         throw new LockRestoreException(
            "Lost " + (lost - lostCount) + " viewsheet sandbox lock entries to a failed " +
            "restore while holding the lock (see bug #77153)");
      }
   }

   /**
    * Check if this thread skipped a sandbox lock acquisition since
    * {@link #getSkippedLockCount()} returned {@code count}.
    */
   private boolean isLockSkippedSince(long count) {
      return getSkippedLockCount() != count;
   }

   /**
    * Release a read (shared) lock.
    */
   public void unlockRead() {
      // see above
      if(!AssetDataCache.isProcessorThread()) {
         thisLock.unlockRead();
      }
   }

   /**
    * Temporarily release all held locks. Must be paired with restoreLocks().
    * Use when calling long-running operations (e.g. getData()) while a write lock is held,
    * to prevent blocking background threads that need a read lock.
    *
    * <p>Safe for re-entrant use: a nested unlockAll()/restoreLocks() pair on the same
    * thread does not discard the state saved by an enclosing unlockAll().</p>
    *
    * <p>On a thread running a script only the locks taken inside the script are released.
    * Locks the thread took before the script started stay held: released while the thread
    * holds the script engine lock they could not be taken back without blocking (#76905).
    * The trade-off is that such a caller's lock stays held across a fetch nested in the
    * script, so other requests on this viewsheet wait for that fetch.</p>
    */
   public void unlockAll() {
      if(!AssetDataCache.isProcessorThread()) {
         thisLock.unlockAll();
      }
   }

   /**
    * Restore locks previously released by {@link #unlockAll()}.
    * Must be called on the same thread that called unlockAll().
    */
   public void restoreLocks() {
      if(!AssetDataCache.isProcessorThread()) {
         thisLock.restoreLocks();
      }
   }

   /**
    * Set the original viewsheet id.
    * @param oid the specified original viewsheet id.
    */
   public void setOriginalID(String oid) {
      this.oid = oid;
   }

   /**
    * Get the original viewsheet id.
    * @return the original viewsheet id.
    */
   public String getOriginalID() {
      return oid;
   }

   /**
    * Save the original worksheet
    */
   public void saveWsData(AssetRepository engine, Viewsheet vs) throws Exception {
      AssetEntry wentry = vs.getBaseEntry();

      if(wentry == null || vs.getBaseWorksheet() == null) {
         return;
      }

      Worksheet latestWs =  (Worksheet) engine.getSheet(
         wentry, null, false, AssetContent.ALL, false);
      Worksheet ws = vs.getOriginalWorksheet();

      if(latestWs != null && latestWs.getLastModified() > ws.getLastModified()) {
         throw new RuntimeException(Catalog.getCatalog().getString("write.back.timeout.failed"));
      }

      if(latestWs != null && isSourceRenamed(ws, latestWs)) {
         throw new MessageException(
            Catalog.getCatalog().getString("write.back.source.changed"), LogLevel.WARN, false,
            ConfirmException.ERROR);
      }

      engine.setSheet(wentry, ws, getUser(), true);
      syncSavedEmbeddedData(vs);

      if(oid != null) {
         ViewsheetService viewsheetService = ViewsheetEngine.getViewsheetEngine();
         RuntimeViewsheet orvs = viewsheetService.getViewsheet(oid, getUser());

         if(orvs != null) {
            orvs.setNeedRefresh(true);
         }
      }
   }

   /**
    * Check if a data source was renamed or moved in the stored worksheet since {@code ws} was
    * loaded. The rename rewrites the stored worksheet without changing its modification time, so
    * writing {@code ws} back would restore the old data source name.
    */
   private static boolean isSourceRenamed(Worksheet ws, Worksheet latestWs) {
      for(Assembly assembly : ws.getAssemblies()) {
         if(assembly instanceof BoundTableAssembly table &&
            latestWs.getAssembly(assembly.getName()) instanceof BoundTableAssembly latest)
         {
            SourceInfo source = table.getSourceInfo();
            SourceInfo latestSource = latest.getSourceInfo();

            if(source != null && latestSource != null &&
               !Tool.equals(source.getPrefix(), latestSource.getPrefix()))
            {
               return true;
            }
         }
      }

      return false;
   }

   /**
    * Bring the base worksheet, which the sandbox queries read, in line with the embedded data
    * just persisted from the original worksheet. The two are separate copies (see
    * Viewsheet.setBaseWorksheet), and the base copy is otherwise only reloaded by
    * RuntimeViewsheet.resetRuntime(), so without this the next refresh or form table lens
    * rebuild reads the pre-save rows and the next save writes them back (Bug #80768). The data
    * is copied in place, so the sandbox's reference to the base worksheet stays valid.
    */
   private void syncSavedEmbeddedData(Viewsheet vs) {
      Worksheet saved = vs.getOriginalWorksheet();
      Worksheet base = vs.getBaseWorksheet();

      if(saved == null || base == null || saved == base) {
         return;
      }

      for(Assembly assembly : saved.getAssemblies()) {
         // snapshot tables share their data between the base and original worksheets
         if(!(assembly instanceof EmbeddedTableAssembly) ||
            assembly instanceof SnapshotEmbeddedTableAssembly)
         {
            continue;
         }

         Assembly target = base.getAssembly(assembly.getName());

         // the base worksheet reads a table a form is bound to through a mirror of the embedded
         // table "<name>_O" (Viewsheet.createMirrorTable), the data is in the embedded table
         if(target instanceof MirrorTableAssembly &&
            ((MirrorTableAssembly) target).getAssemblyName().equals(
               assembly.getName() + Viewsheet.OUTER_TABLE_SUFFIX))
         {
            target = base.getAssembly(((MirrorTableAssembly) target).getAssemblyName());
         }

         if(target instanceof EmbeddedTableAssembly && target.getClass() == assembly.getClass()) {
            XEmbeddedTable data = ((EmbeddedTableAssembly) assembly).getEmbeddedData();
            EmbeddedTableAssembly targetTable = (EmbeddedTableAssembly) target;

            if(data != null && targetTable.getEmbeddedData() != data) {
               targetTable.setEmbeddedData((XEmbeddedTable) data.clone());

               // the lenses the worksheet sandbox cached for this table, and for the tables
               // built on it, still hold the rows from before the save
               if(wbox != null) {
                  wbox.reset(targetTable.getAssemblyEntry(), true);
               }
            }
         }
      }
   }

   /**
    * Write back the form data to the worksheet embedded table.
    * note: this function only used for the vs form table which binding source is an embeded
    * worksheet table.
    */
   public void writeBackFormData(TableVSAssembly assembly) {
      Viewsheet vs = assembly.getViewsheet();
      Worksheet ws = vs == null ? null : vs.getOriginalWorksheet();

      if(ws == null) {
         return;
      }

      Catalog catalog = Catalog.getCatalog();
      String name = assembly.getAbsoluteName();
      TableVSAssemblyInfo info = (TableVSAssemblyInfo) assembly.getVSAssemblyInfo();

      if(!info.isForm() || !info.isWriteBack()) {
         return;
      }

      SourceInfo sinfo = info.getSourceInfo();
      String source = sinfo == null ? null : sinfo.getSource();
      Assembly wsAssembly = source == null ? null : ws.getAssembly(source);

      if(wsAssembly == null || !(wsAssembly instanceof EmbeddedTableAssembly)) {
         throw new RuntimeException(
            catalog.getString("write.back.failed.wrongSource", name));
      }

      EmbeddedTableAssembly wstable = (EmbeddedTableAssembly) wsAssembly;
      XEmbeddedTable embedded = wstable.getEmbeddedData();
      FormTableLens form = null;

      try {
         form = getFormTableLens(name);
      }
      catch(Exception ex) {
         LOG.error(catalog.getString("write.back.failed.noFormData", name), ex);
         return;
      }

      FormTableRow[] rows = form.rows();

      if(rows == null || rows.length == 0) {
         throw new RuntimeException(catalog.getString("write.back.failed.noData", name));
      }

      Map<Integer, Integer> cmap = getColumnMapping(assembly, wstable);

      // The form lens holds only the visible columns, so the embedded columns it does not map
      // (e.g. a hidden ID column) are not in any lens row. A delete/insert moves lens rows to
      // other positions, so carry those columns along with their row, by the row's base index,
      // from a copy taken before the loop overwrites embedded rows in place. This assumes the
      // lens was built from the embedded table as it still is now, as the positional write of
      // the mapped columns already does.
      int hrows = embedded.getHeaderRowCount();
      int oldRowCount = embedded.getRowCount();
      int colCount = embedded.getColCount();
      Set<Integer> mapped = new HashSet<>(cmap.values());
      List<Integer> unmapped = new ArrayList<>();

      for(int c = 0; c < colCount; c++) {
         if(!mapped.contains(c)) {
            unmapped.add(c);
         }
      }

      Object[][] oldValues = new Object[oldRowCount][];

      if(!unmapped.isEmpty()) {
         for(int r = hrows; r < oldRowCount; r++) {
            oldValues[r] = new Object[colCount];

            for(int c : unmapped) {
               oldValues[r][c] = embedded.getObject(r, c);
            }
         }
      }

      for(int i = hrows; i < rows.length; i++) {
         if(rows[i] == null) {
            continue;
         }

         for(int j = 0; j < rows[i].size(); j++) {
            int c = cmap.get(j);

            if(c != -1) {
               embedded.setObject(i, c, rows[i].get(j));
            }
         }

         int base = rows[i].getBaseRowIndex();
         boolean fresh = rows[i].getRowState() == FormTableRow.ADDED || base < hrows ||
            base >= oldRowCount;

         for(int c : unmapped) {
            embedded.setObject(i, c, fresh ? null : oldValues[base][c]);
         }

         // the row is now at embedded row i, a later apply on this lens must find it there
         rows[i].commit(i);
      }

      int size = embedded.getRowCount();

      if(size > rows.length) {
         for(int r = size - 1; r >= rows.length; r--) {
            embedded.deleteRow(r);
         }
      }
   }

   /**
    * Create default columnselection for embedded worksheet assembly.
    */
   private ColumnSelection getDefaultColumnSelection(EmbeddedTableAssembly table) {
      if(table instanceof SnapshotEmbeddedTableAssembly) {
         return ((SnapshotEmbeddedTableAssembly) table).getDefaultColumnSelection();
      }

      XEmbeddedTable data = table.getEmbeddedData();
      ColumnSelection columns = new ColumnSelection();

      for(int i = 0; i < data.getColCount(); i++) {
         String header = AssetUtil.format(XUtil.getHeader(data, i));
         String type = data.getDataType(i);
         DataRef attr = new AttributeRef(null, header);
         ColumnRef column = new ColumnRef(attr);

         if(type == null) {
            type = Tool.getDataType(data.getColType(i));
         }

         column.setDataType(type);
         columns.addAttribute(column);
      }

      return columns;
   }

   /**
    * Return column map index for form table.
    * @param vstable  the vs embedded form table.
    * @param wstable  the worksheet embedded table.
    */
   private Map<Integer, Integer> getColumnMapping(TableVSAssembly vstable,
                                                  EmbeddedTableAssembly wstable)
   {
      Map<Integer, Integer> map = new HashMap<>();
      ColumnSelection cols = vstable.getColumnSelection();
      ColumnSelection cols1 = getDefaultColumnSelection(wstable);

      for(int i  = 0; i < cols.getAttributeCount(); i++) {
         int idx = cols1.indexOfAttribute(cols.getAttribute(i));

         if(idx == -1) {
            throw new RuntimeException(Catalog.getCatalog().getString(
               "write.back.failed.notFindColumn", cols.getAttribute(i), wstable.getName()));
         }

         map.put(i, idx);
      }

      return map;
   }

   /**
    * The sandbox that owns the assembly named {@code assemblyName}, relative to this sandbox: this
    * sandbox for a plain name, else the embedded viewsheet's sandbox for a qualified name
    * ({@code "EVS.Input"} -> {@code getSandbox("EVS")}). The one implementation;
    * {@code CoreLifecycleService.getSandbox(box, name)} delegates here. A write-back input writes to
    * the original worksheet of this sandbox, so the write and any check made before it both resolve
    * here -- on the sandbox, not through a proxied service bean.
    *
    * @return the owning sandbox, or {@code null} if the embedded viewsheet is not found.
    */
   public ViewsheetSandbox getSandboxForAssembly(String assemblyName) {
      int index = assemblyName.lastIndexOf('.');
      return index < 0 ? this : getSandbox(assemblyName.substring(0, index));
   }

   /**
    * Write back data to ws embedded table directly for form elements.
    * @param engine  the asset repository.
    * @param wsTableName  the write back worksheet table name.
    * @param column       the write back ws table column name.
    * @param row          the write back ws table row.
    * @param value        the write back cell data.
    */
   public void writeBackFormDataDirectly(AssetRepository engine, String wsTableName,
                                         String column, int row, Object value)
      throws Exception
   {
      WriteBackRefusal refusal = getWriteBackRefusal(wsTableName, column, row);

      // a target the caller bound wrongly is a user-facing refusal, not an internal error: a plain
      // MessageException (never a subclass) is what the external-service dispatcher names instead of a 500
      if(refusal != null) {
         throw new MessageException(refusal.message(), LogLevel.WARN, false,
                                    ConfirmException.ERROR);
      }

      if(wsTableName == null || column == null) {
         return;
      }

      Worksheet ws = vs.getOriginalWorksheet();

      if(ws == null) {
         return;
      }

      EmbeddedTableAssembly wstable = (EmbeddedTableAssembly) ws.getAssembly(wsTableName);
      ColumnSelection cols = wstable.getColumnSelection();
      int col = cols.indexOfAttribute(cols.getAttribute(column));
      wstable.getEmbeddedData().setObject(row, col, value);
      saveWsData(engine, vs);
   }

   /**
    * Why {@link #writeBackFormDataDirectly} would refuse to write {@code column}/{@code row} of
    * {@code wsTableName}, decided against this sandbox's original worksheet. One predicate shared
    * by the write and by callers that must refuse before changing anything.
    *
    * @return the refusal, or {@code null} when the write would go ahead or is a silent no-op
    *         (no table or column given, or no original worksheet).
    */
   public WriteBackRefusal getWriteBackRefusal(String wsTableName, String column, int row) {
      if(wsTableName == null || column == null) {
         return null;
      }

      Worksheet ws = vs.getOriginalWorksheet();

      if(ws == null) {
         return null;
      }

      Catalog catalog = Catalog.getCatalog();
      Assembly wsAssembly = ws.getAssembly(wsTableName);

      if(!(wsAssembly instanceof EmbeddedTableAssembly wstable)) {
         return new WriteBackRefusal(
            catalog.getString("write.back.failed.wrongSource", wsTableName), -1, -1);
      }

      ColumnSelection cols = wstable.getColumnSelection();

      if(cols.indexOfAttribute(cols.getAttribute(column)) == -1) {
         return new WriteBackRefusal(
            catalog.getString("write.back.failed.notFindColumn", column, wsTableName), -1, -1);
      }

      XEmbeddedTable embedded = wstable.getEmbeddedData();

      if(row < embedded.getHeaderRowCount() || row >= embedded.getRowCount()) {
         return new WriteBackRefusal(
            catalog.getString("write.back.failed.rowInvalid", row, wsTableName),
            embedded.getHeaderRowCount(), embedded.getRowCount() - 1);
      }

      return null;
   }

   /**
    * A refused direct write-back target.
    *
    * @param message      the localized reason.
    * @param firstDataRow the first writable row when the row is what was refused, else -1.
    * @param lastDataRow  the last writable row when the row is what was refused, else -1 (less
    *                     than {@code firstDataRow} when the table has no data rows).
    */
   public record WriteBackRefusal(String message, int firstDataRow, int lastDataRow) {
   }

   public void setLimitMessage(String assembly, String message) {
      if(limitMessages == null) {
         limitMessages = new ConcurrentHashMap<>();
      }

      if(message == null) {
         limitMessages.remove(assembly);
      }
      else {
         limitMessages.put(assembly, message);
      }
   }

   public String getLimitMessage(String assembly) {
      return limitMessages == null ? null : limitMessages.get(assembly);
   }

   /**
    * Record which limit cut an assembly's rows and its row count, next to its limit message.
    * Passing a null kind removes the entry.
    */
   public void setLimitInfo(String assembly, String kind, int rows) {
      if(limitInfos == null) {
         limitInfos = new ConcurrentHashMap<>();
      }

      if(kind == null) {
         limitInfos.remove(assembly);
      }
      else {
         limitInfos.put(assembly, new LimitInfo(kind, rows));
      }
   }

   public LimitInfo getLimitInfo(String assembly) {
      return limitInfos == null ? null : limitInfos.get(assembly);
   }

   /**
    * The limit behind a limit message: where it was set and how many rows it allows.
    */
   public static final class LimitInfo {
      /** Set in the table's own Max Rows property. */
      public static final String TABLE = "table";
      /** Set at the data layer: a worksheet table, a mirror, a query or a source. */
      public static final String DATA = "data";
      /** Set by the system (table.output.maxrow). */
      public static final String SYSTEM = "system";

      public LimitInfo(String kind, int rows) {
         this.kind = kind;
         this.rows = rows;
      }

      public String getKind() {
         return kind;
      }

      public int getRows() {
         return rows;
      }

      private final String kind;
      private final int rows;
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
      openedBookmark = bookmark;
   }

   /**
    * Reset the table metadata.
    * @param table the specified table.
    */
   public void resetTableMetaData(String table) {
      if(metarep != null) {
         metarep.resetTableMetaData(table);
      }
   }

   /**
    * Check if this is a viewsheet used in binding pane.
    */
   public boolean isBinding() {
      return binding;
   }

   public void setBinding(boolean binding) {
      this.binding = binding;
   }

   public Map<Integer, Set<String>> getDelayedVisibilityAssemblies() {
      return Collections.unmodifiableMap(delayedVisibilityAssemblies);
   }

   public void addDelayedVisibilityAssemblies(int delay, Set<String> assemblies) {
      delayedVisibilityAssemblies.computeIfAbsent(delay, k -> new HashSet<>()).addAll(assemblies);
   }

   public void clearDelayedVisibilityAssemblies() {
      delayedVisibilityAssemblies.clear();
   }

   public List<String> getParentVsIds() {
      return parentVsIds;
   }

   private List<String> computeParentVsIds(String name) {
      if(root == null) {
         return null;
      }

      List<String> parentVsIds = new ArrayList<>();
      parentVsIds.add(root.getAssetEntry().toIdentifier());

      String[] parts = name.split("\\.");
      Viewsheet vs = root.getViewsheet();

      for(String part : parts) {
         VSAssembly assembly = vs.getAssembly(part);

         if(assembly instanceof Viewsheet) {
            Viewsheet childVs = (Viewsheet) assembly;

            if(childVs.getEntry() != null) {
               parentVsIds.add(childVs.getEntry().toIdentifier());
            }
         }
      }

      parentVsIds.remove(parentVsIds.size() - 1);

      return parentVsIds;
   }

   private static final String NULL = "__null__";
   private static final ThreadLocal<Boolean> schanged = new ThreadLocal<>();
   private static final ThreadLocal<Boolean> execDValues = new ThreadLocal<>();
   private static final ThreadLocal<Integer> exportScriptSkipDepth =
      ThreadLocal.withInitial(() -> 0);
   private static final ThreadLocal<Set<String>> execAssemblies =
           ThreadLocal.withInitial(HashSet::new);
   // charts whose rich title rules this thread is matching
   private static final ThreadLocal<Set<String>> matchingTitles =
      ThreadLocal.withInitial(HashSet::new);
   // charts whose rich title presence this thread is updating
   private static final ThreadLocal<Set<String>> presenceTitles =
      ThreadLocal.withInitial(HashSet::new);
   // assemblies whose data fetch this thread is preparing
   private static final ThreadLocal<Set<String>> fetchingData = new ThreadLocal<>();
   // the charts whose compared periods this thread is querying, null for none
   private static final ThreadLocal<Set<String>> readingPeriods = new ThreadLocal<>();
   // the last request in which a KPI card failed
   private final Map<String, WeakReference<List<Exception>>> cardFailures =
      new ConcurrentHashMap<>();
   // the KPI cards whose data this thread is reading
   private static final ThreadLocal<Set<String>> readingCards =
      ThreadLocal.withInitial(HashSet::new);
   // failures of the update before an assembly's query, by identity, see isUpdateFailure()
   private static final Cache<Throwable, Boolean> updateFailures =
      Caffeine.newBuilder().weakKeys().build();
   private static final Logger LOG = LoggerFactory.getLogger(ViewsheetSandbox.class);
   private static final String FORM_OPTION = "__FORM_OPTION__";
   private static final String DEBOUNCER_KEY = "ViewsheetSandbox.debouncer";
   private static final int ALL = 0;

   public AtomicBoolean needRefresh = new AtomicBoolean();
   // run view during export it.
   public static final ThreadLocal<Boolean> exportRefresh =
      ThreadLocal.withInitial(() -> Boolean.FALSE);
   // a refresh that must keep the runtime values scripts and events wrote (the refresh an external-service
   // script run triggers), but still reruns onLoad and recomputes the dependents. (79395)
   public static final ThreadLocal<Boolean> keepRuntimeValuesRefresh =
      ThreadLocal.withInitial(() -> Boolean.FALSE);
   private boolean refreshing = false;
   private final AssetEntry entry; // asset entry
   private Viewsheet vs; // current viewsheet
   // assembly names an in-flight query is using that exist only in its own private
   // viewsheet; shared with every temporary box, see createTemporaryBox()
   // a count rather than a flag, so overlapping registrations of one name each hold the
   // guard. Every mutation is a single atomic map operation (merge / computeIfPresent):
   // a mutable value read out of the map and updated afterwards would leave a window in
   // which the entry is removed and the increment orphaned.
   private final Map<String, Integer> activeTempAssemblies = new ConcurrentHashMap<>();
   private final TableMetaDataRepository metarep; // table metadata repository
   private AssetQuerySandbox wbox; // worksheet sandbox
   private final ViewsheetSandbox root; // root viewsheet sandbox
   private final ViewsheetSandbox exportSource; // the sandbox this is an export view of, or null
   private ViewsheetScope scope; // script scope
   private ViewsheetScope initScope; // script scope after onInit
   private final DataMap dmap; // data map
   private final DataMap dKeyMap; // data map
   // the max rows applied to the data of an output assembly's value, overwritten by each query
   private final Map<String, Integer> outputMaxRows = new ConcurrentHashMap<>();
   private final VariableTable myvars; // variables without a worksheet sandbox
   private final Map<String, FormTableLens> fmap; // form table map
   // the times each form table is reset, a form table built across a reset isn't cached
   private final Map<String, Long> fgens;
   private final DataFreshnessTracker dataFreshness = new DataFreshnessTracker();
   private final Set<String> scriptChangedFormSet; // form table updated by script.
   private final Map<String, Long> tmap; // clear timestamp map
   // the times a query cancelled by newer changes is run at most, see
   // executeDataAfterChangeCancel()
   private static final int MAX_CHANGE_CANCEL_ATTEMPTS = 20;
   // the times a form table reset while it is built is built at most, see getFormTableLens()
   private static final int MAX_FORM_RESET_ATTEMPTS = 3;
   private final Set<String> vset; // view set
   private final Map<String, ViewsheetSandbox> bmap; // viewsheet sandbox map
   // the root variables this embedded sandbox inherited, at creation or the last push
   private final Map<String, Object> inheritedVars;
   private final Map<String, Image> images; // image map
   private final Map<String, Painter> painters; // painter map
   private final Map<String, VGraphPair> pairs; // graph pairs map
   private Principal user; // current user
   private final int vmode; // viewsheet mode
   private final QueryManager queryMgr = new QueryManager(); // general query manager
   private boolean disposed = false;
   private boolean ifiltering = false;
   private final Object mvLock = new Object(); // mvDisabled lock
   private boolean mvDisabled = false;
   private final boolean outputNullToZero = "true".equals(SreeEnv.getProperty("output.null.to.zero"));
   private final Set<String> nolimit; // tables to ignore time limit
   private final Map<String, QueryManager> qmgrs; // specific query manager for each assembly
   private final Map<String, Object> flyoverLocks; // per-assembly lock for flyover coordination
   private final Map<String, FlyoverRequest> flyoverRequests; // latest flyover request per assembly
   private final Map<String, FlyoverRequest> flyoverRunning; // running flyover request per assembly
   private final Set<String> flyoverCancelled; // assemblies whose flyover query was cancelled
   private long selectionTS; // selection timestamp
   private long touchTS = -1; // touch timestamp of data changes
   private long execTS = -1; // last execution time
   // when the data in the data map was read, kept when a reset or a failure drops the data
   private final DataMap readTimes;
   private ScheduleInfo scheduleInfo = new ScheduleInfo(true, null);
   private String rid = null; // box id
   private final Object scopeLock = new Object(); // script scope
   private String lastOnInit = "";
   private boolean isSafariOniOS = false;
   private long cancelTs = -1;
   private String exportFormat = null;
   private final AtomicInteger exportDepth = new AtomicInteger();
   private String oid; // original runtime viewsheet id
   private final Map<String, ReentrantLock> graphLocks = new ConcurrentHashMap<>();
   // A thread running a script holds that script engine's execution lock, and other threads
   // hold this lock while they wait for the engine lock (e.g. CalcTableVSAQuery holds the
   // write lock across clens.process(), getVSTableLens0() the read lock across
   // executeScript()). So a script thread must never block on this lock, or the two form a
   // deadlock that takes the whole viewsheet with it (#76905): for it, lockRead()/lockWrite()
   // only try the lock and proceed without it if it is not available, and unlockAll() keeps
   // the locks it took before the script started. See UpgradableReadWriteLock.
   // The overall order is: this lock -> assembly monitors -> monitors held across script
   // execution (e.g. CalcTableLens.process0) -> engine lock -> GraalJavaScriptEnv monitor
   // (leaf). The one intentional exception is PostProcessor$ConditionFilter2, which takes its
   // AssetQuerySandbox's engine lock before its own monitor (#5506, #76918).
   // isScriptThread() is true inside any engine's exec (viewsheet, worksheet or report), a
   // deliberately conservative predicate: it also covers cross-sandbox/embedded scripts.
   private final UpgradableReadWriteLock thisLock;
   private Object pviewsheet = new PViewsheetScriptable();
   private Map<String, String> limitMessages; //record the asselby limit message.
   private Map<String, LimitInfo> limitInfos; //record which limit cut the assembly's rows.
   private VSBookmarkInfo openedBookmark; // the current opened bookmark
   private boolean onLoadExeced = false;
   private Exception exportScriptError; // onLoad failure from prepareForExport()
   private volatile Exception exportSkippedScript; // component script failure an export skipped
   private TableLoadException exportLoadFailure; // onLoad load failure from prepareForExport()
   private final Set<String> exportFailedAssemblies = new LinkedHashSet<>();
   private boolean parametersApplied = false;
   // Accessed only while the write lock is held (resetRuntime → reset → applyParameterToInput),
   // so a plain HashSet is safe here; no concurrent access occurs outside that path.
   private final Set<String> parametersAppliedAssemblies = new HashSet<>();
   private Map<String, Boolean> normalColumns = new ConcurrentHashMap<>();
   private boolean binding; // true if in binding pane
   private final Map<Integer, Set<String>> delayedVisibilityAssemblies = new ConcurrentHashMap<>();
   private final List<String> parentVsIds;
}
