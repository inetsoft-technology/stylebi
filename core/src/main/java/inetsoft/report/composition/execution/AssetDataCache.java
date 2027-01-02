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

import com.google.common.util.concurrent.Striped;
import inetsoft.mv.MVAssetQuery;
import inetsoft.mv.RuntimeMV;
import inetsoft.report.TableFilter;
import inetsoft.report.TableLens;
import inetsoft.report.composition.WorksheetService;
import inetsoft.report.composition.graph.VSDataSet;
import inetsoft.report.filter.BinaryTableFilter;
import inetsoft.report.internal.table.CancellableTableLens;
import inetsoft.report.lens.CalcTableLens;
import inetsoft.report.lens.DistinctTableLens;
import inetsoft.report.lens.FailedQueryInspector;
import inetsoft.report.lens.FormulaTableLens;
import inetsoft.report.lens.JoinTableLens;
import inetsoft.report.lens.SelfJoinTableLens;
import inetsoft.report.lens.SetTableLens;
import inetsoft.report.lens.xnode.XNodeTableLens;
import inetsoft.report.script.formula.AssetQueryScope;
import inetsoft.sree.SreeEnv;
import inetsoft.sree.security.PermissionRequestScope;
import inetsoft.uql.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.uql.util.QueryManager;
import inetsoft.uql.util.XUtil;
import inetsoft.util.*;
import inetsoft.util.script.FormulaContext;
import inetsoft.util.script.ScriptEnv;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import inetsoft.web.admin.monitoring.MonitorLevelService;
import inetsoft.web.messaging.MessageAttributes;
import inetsoft.web.messaging.MessageContextHolder;
import inetsoft.web.vswizard.recommender.execution.WizardDataExecutor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;

import java.beans.PropertyChangeListener;
import java.security.Principal;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.Lock;
import java.util.stream.Collectors;

/**
 * AssetDataCache, the cache of asset data. It only caches runtime data, so that
 * two same queries will not run twice.
 *
 * @version 8.5
 * @author InetSoft Technology Corp
 */
public class AssetDataCache extends DataCache<DataKey, TableLens> {
   /**
    * Get the data. If the data doesn't exist, execute the query and add to
    * cache.
    * @param id the specified box id, null if nonexistent.
    * @param table the specified table.
    * @param box the specified asset query sandbox.
    * @param qmgr the specified query manager.
    */
   public TableLens getData(String id, TableAssembly table,
                            AssetQuerySandbox box, QueryManager qmgr)
      throws Exception
   {
      return getData(id, table, box, null, AssetQuerySandbox.RUNTIME_MODE, true, -1, qmgr);
   }

   /**
    * Get the data. If the data doesn't exist, execute the query and add to
    * cache.
    * @param id the specified box id, null if nonexistent.
    * @param table the specified table.
    * @param box the specified asset query sandbox.
    * @param ignoredVars ignored variables.
    * @param mode the specified mode.
    * @param limit true to check for query time limitations
    * @param ts if > 0, the creation timestamp of data. data older than the timestamp is discarded.
    * @param qmgr the specified query manager.
    */
   public TableLens getData(String id, TableAssembly table,
                            AssetQuerySandbox box, Set ignoredVars,
                            int mode, boolean limit, long ts,
                            QueryManager qmgr)
      throws Exception
   {
      return getData0(id, table, box, ignoredVars, mode, limit, ts, qmgr);
   }

   /**
    * Check if data is a chart data set whose table chain a cancel cut short, by whichever
    * query manager cancelled the shared table (bug #78342). A table with a load failure also
    * reports cancelled, but it stays as it was cached: running its query again would not help.
    */
   public static boolean isDataSetCancelled(Object data) {
      return data instanceof VSDataSet dataSet && isCancelled(dataSet.getTable()) &&
         getLoadException(dataSet.getTable()) == null;
   }

   /**
    * Get the cached data.
    * @param key the data key in the cache.
    * @param ts if > 0, the creation timestamp of data. data older than the timestamp is discarded.
    * @return cached data or null if cache doesn't exist.
    */
   public TableLens getCachedData(DataKey key, long ts) {
      // if the cache is cleared for the depended data source, don't use cached data.
      // run a new query to fetch fresh data
      if(!dependenceMap.containsKey(key)) {
         remove(key);
      }

      TableFilter2 filter = (TableFilter2) get(key, ts);

      // a table whose formula a script timeout stopped fails the reads of that cell: computed
      // again, not handed to another reader (bug #77949)
      if(filter != null && (filter.isChanged() || isCancelled(filter) || isStopped(filter) ||
         isFailedQueryResult(filter)))
      {
         filter = null;
      }

      return filter == null ? null : filter.clone();
   }

   // the design table substituted for a failed query, or a copy of its rows that carries the mark
   private static boolean isFailedQueryResult(XTable lens) {
      return FailedQueryInspector.findFailedQueryCause(lens) != null;
   }

   // Check if table or sub-table cancelled
   public static boolean isCancelled(TableLens lens) {
      if(lens instanceof CancellableTableLens && ((CancellableTableLens) lens).isCancelled()) {
         return true;
      }

      if(lens instanceof SetTableLens) {
         for(int i = 0; i < ((SetTableLens) lens).getTableCount(); i++) {
            if(isCancelled(((SetTableLens) lens).getTable(i))) {
               return true;
            }
         }

         return false;
      }
      else if(lens instanceof BinaryTableFilter) {
         return isCancelled(((BinaryTableFilter) lens).getLeftTable()) ||
            isCancelled(((BinaryTableFilter) lens).getRightTable());
      }
      else if(lens instanceof TableFilter) {
         return isCancelled(((TableFilter) lens).getTable());
      }

      return false;
   }

   /**
    * Get the exception that stopped loading the rows of a query result under a lens, e.g. a
    * database error raised while reading the result set. The lens holds only the rows read
    * before the failure, so it must not be reused or materialized (Bug #77901). It looks
    * through the same wrappers as {@link #isCancelled(TableLens)}.
    *
    * @param lens the lens to check.
    *
    * @return the load failure, or {@code null} if no query result under the lens has one.
    */
   public static Exception getLoadException(TableLens lens) {
      if(lens instanceof XNodeTableLens) {
         return ((XNodeTableLens) lens).getLoadException();
      }

      if(lens instanceof SetTableLens) {
         for(int i = 0; i < ((SetTableLens) lens).getTableCount(); i++) {
            Exception ex = getLoadException(((SetTableLens) lens).getTable(i));

            if(ex != null) {
               return ex;
            }
         }

         return null;
      }
      else if(lens instanceof BinaryTableFilter) {
         Exception ex = getLoadException(((BinaryTableFilter) lens).getLeftTable());
         return ex != null ? ex : getLoadException(((BinaryTableFilter) lens).getRightTable());
      }
      else if(lens instanceof TableFilter) {
         return getLoadException(((TableFilter) lens).getTable());
      }

      return null;
   }

   /**
    * Check if a formula of the table or a sub-table was stopped by a script timeout or cancel,
    * so its cell fails every read. A cache treats such a table as not cached, and the next
    * reader computes it again with fresh formula vars (bug #77949). The same applies to a
    * distinct or join table whose base read a script timeout or cancel interrupted
    * (bug #78100).
    */
   public static boolean isStopped(TableLens lens) {
      // check the table itself before its base tables: a join table hides its delegate
      if(lens instanceof FormulaTableLens formula && formula.isStopped() ||
         lens instanceof CalcTableLens calc && calc.isStopped() ||
         lens instanceof DistinctTableLens distinct && distinct.isStopped() ||
         lens instanceof SelfJoinTableLens selfJoin && selfJoin.isStopped() ||
         lens instanceof JoinTableLens join && join.isStopped())
      {
         return true;
      }

      if(lens instanceof SetTableLens) {
         for(int i = 0; i < ((SetTableLens) lens).getTableCount(); i++) {
            if(isStopped(((SetTableLens) lens).getTable(i))) {
               return true;
            }
         }

         return false;
      }
      else if(lens instanceof BinaryTableFilter) {
         return isStopped(((BinaryTableFilter) lens).getLeftTable()) ||
            isStopped(((BinaryTableFilter) lens).getRightTable());
      }
      else if(lens instanceof TableFilter) {
         return isStopped(((TableFilter) lens).getTable());
      }

      return false;
   }

   /**
    * Set the cached data.
    * @param key the data key in the cache.
    * @param data to add to the cache.
    * @param table the specified table assembly.
    * @return the copy of the cached data for the caller. The cache keeps its own copy, as it
    * hands every other reader one, so a reader's own state is never the cache's (bug #78200).
    */
   public TableLens setCachedData(DataKey key, TableLens data, TableAssembly table) {
      if(key == null || table instanceof DataTableAssembly) {
         return data;
      }

      TableFilter2 filter = new TableFilter2(data);
      resetMV(table, filter);
      DataReadTime reads = DataReadTime.current();
      filter.setReadTime(reads == null ? DataReadTime.NONE : reads.get());
      addCache(key, filter, table);
      return filter.clone();
   }

   /**
    * Check if the reader of a sandbox is a scheduled run, which must fail rather than use
    * partial data.
    */
   static boolean isScheduler(AssetQuerySandbox box, VariableTable vars) {
      try {
         // ViewsheetSandbox.isScheduleAction() is not used: it only means a scheduled task is
         // not cancelled by script, and is true for every interactive sandbox. A scheduled run
         // is marked by __is_scheduler__ alone (bug #78407).
         if(vars == null && box != null) {
            vars = box.getVariableTable();
         }

         Object scheduler = vars == null ? null : vars.get("__is_scheduler__");
         return Boolean.TRUE.equals(scheduler) || "true".equals(scheduler);
      }
      catch(Exception ex) {
         return false;
      }
   }

   /**
    * Remove a data item from the cache.
    * @param key the data key in the cache.
    */
   public Object removeCachedData(DataKey key) {
      return removeCache(key);
   }

   /**
    * Remove cached data with dependency on table, directly or indirectly.
    * !! this is currently only used to handle dependency from embedded table that
    * !! is modified from input vs assembly. enhancements may be needed if it's
    * !! used for more general cases.
    */
   public void removeCacheDependence(TableAssembly table) {
      if(table == null) {
         return;
      }

      AssemblyEntry entry = table.getAssemblyEntry();
      Worksheet ws = table.getWorksheet();
      List<AssemblyEntry> removed = removeCacheDependence(entry + "");

      // remove all cached data of tables depending on this table, as recorded in TableAssembly
      Arrays.stream(ws.getDependings(entry)).forEach(ref -> {
         removeCacheDependence(ref.getEntry() + "");
      });

      // remove all cached data of tables depending on this table, as recorded in AssetDataCache
      removed.stream().forEach(a -> removeCacheDependence((TableAssembly) ws.getAssembly(a)));
   }

   /**
    * Remove cached data for a source (query) or a table assembly.
    * @param source name of the query or table assembly AssemblyEntry.
    * @return the entries that is removed from the cache.
    */
   public List<AssemblyEntry> removeCacheDependence(String source) {
      DistributedTableCacheStore store = distributedTableCacheStoreProvider.getObject();

      // find entries matching the source
      List<DataKey> entries = dependenceMap.entrySet().stream()
         .filter(entry -> source != null && source.equals(entry.getValue()))
         .map(entry -> entry.getKey())
         .collect(Collectors.toList());

      // remove the entries
      entries.stream().forEach(key -> {
         dependenceMap.remove(key);
         Principal keyPrincipal = principalMap.get(key);
         Principal oldPrincipal = ThreadContext.getContextPrincipal();

         try {
            if(keyPrincipal != null) {
               ThreadContext.setContextPrincipal(keyPrincipal);
            }

            if(store.exists(key)) {
               store.remove(key);
            }
         }
         finally {
            if(keyPrincipal != null) {
               ThreadContext.setContextPrincipal(oldPrincipal);
            }
         }

         // recursively remove the parent dependency
         removeCacheDependence(key.getAssemblyEntry().toString());
      });

      return entries.stream().map(key -> key.getAssemblyEntry()).collect(Collectors.toList());
   }

   private void addCache(DataKey key, TableLens data, TableAssembly table) {
      put(key, data, key.getTimeout());
      putDependence(key, table);
   }

   private Object removeCache(DataKey key) {
      DistributedTableCacheStore store = distributedTableCacheStoreProvider.getObject();
      Principal keyPrincipal = principalMap.get(key);
      Principal oldPrincipal = ThreadContext.getContextPrincipal();

      try {
         if(keyPrincipal != null) {
            ThreadContext.setContextPrincipal(keyPrincipal);
         }

         if(store.exists(key)) {
            store.remove(key);
         }
      }
      finally {
         if(keyPrincipal != null) {
            ThreadContext.setContextPrincipal(oldPrincipal);
         }
      }

      dependenceMap.remove(key);
      principalMap.remove(key);
      return remove(key);
   }

   /**
    * Cancel the pending queries for id.
    */
   public void cancel(String id) {
      cancel0(id, true);
   }

   /**
    * Cancel the pending queries for id.
    */
   public void cancel(String id, boolean force) {
      cancel0(id, force);
   }

   /**
    * Clear the cached data.
    */
   public void clearCache() {
      clear();
   }

   /**
    * Get the key to be used in the cache for the specified table.
    * @param formatted <tt>true</tt> if cache formatted table.
    */
   public static DataKey getCacheKey(TableAssembly table, AssetQuerySandbox box,
                                     Set ignoredVars, int mode, boolean formatted)
      throws Exception
   {
      return getCacheKey(table, box, ignoredVars, mode, formatted, null);
   }

   /**
    * Get the key to be used in the cache for the specified table.
    * @param formatted <tt>true</tt> if cache formatted table.
    */
   public static DataKey getCacheKey(TableAssembly table, AssetQuerySandbox box, Set ignoredVars,
                                     int mode, boolean formatted, VariableTable extraVars)
      throws Exception
   {
      return getCacheKey(table, box, ignoredVars, mode, formatted, extraVars, null);
   }

   /**
    * Get the key to be used in the cache for the specified table.
    * @param formatted <tt>true</tt> if cache formatted table.
    */
   public static DataKey getCacheKey(TableAssembly table, AssetQuerySandbox box, Set ignoredVars,
                                     int mode, boolean formatted, VariableTable extraVars,
                                     VariableTable runtimeVars)
      throws Exception
   {
      if(table instanceof DataTableAssembly) {
         return null;
      }

      // explicitly set no cache?
      if("true".equals(table.getProperty("no_cache"))) {
         return null;
      }

      // @by billh, do not cache data for mv. If we do like that, mv data
      // will always be stored in memory, which occupies much memory and
      // might cause OOM
      // @by jasons, this was causing a separate copy of the data to be held for
      // each viewsheet instance. One user could open the same viewsheet
      // repeatedly, creating a new instance each time. This was causing massive
      // memory consumption for large tables and unresponsiveness when swapping
      // occurred. Note that MVQuery has been modified to use an XSwappableTable
      // for *any* table over 10,000 rows to prevent memory issues in the data
      // cache.
      if("false".equals(SreeEnv.getProperty("mv.cache.data")) && containsMV(table)) {
         return null;
      }

      // if cache is not enabled, cache 15 seconds for temporary usage
      // see bug1319492898101, if the viewsheet contains form assembly,
      // we should cache with short timeout so that the data will update
      // immediately after update the database when reopen the viewsheet
      long timeout = -1L;

      if("true".equals(box.getVariableTable().get("_FORM_"))) {
         timeout = 5000L;
      }
      else if(!isCacheEnabled(mode)) {
         timeout = 15000L;
      }

      Principal user = box.getUser();
      WorksheetInfo winfo = box.getWorksheet().getWorksheetInfo();
      VariableTable keyVars = getVariableTable(box, ignoredVars, extraVars, runtimeVars, mode);

      // the data of a read with no max rows cut is not the data of the same query with it (Bug
      // #85437): the cache normalizer would otherwise let the two share one entry, and so
      // would the base tables the read reaches. The variable table here is this call's own copy.
      if(keyVars != null && ("true".equals(table.getProperty(XQuery.HINT_IGNORE_MAX_ROWS)) ||
                             PreAssetQuery.isWithoutMaxRows(box)))
      {
         // not a "__" name: VariableTable.printKey leaves those out of the key
         keyVars.put("ignore.max.rows", "true");
      }

      return DataKey.create(table,
                            keyVars,
                            user, mode, formatted, winfo.getDesignMaxRows(),
                            winfo.getPreviewMaxRow(), box.isIgnoreFiltering(), timeout);
   }

   /**
    * Check if cache is enabled by the given mode.
    */
   private static boolean isCacheEnabled(int mode) {
      // live mode will always enable cache; runtime mode will check
      // whether cache option is turned on
      return mode != AssetQuerySandbox.RUNTIME_MODE ||
         !"false".equals(SreeEnv.getProperty("query.cache.data"));
   }

   /**
    * Disable all caching to force data query to execute on every refresh.
    */
   public static boolean isDebugData() {
      return "true".equals(SreeEnv.getProperty("debug.data"));
   }

   /**
    * Get variable table.
    */
   private static VariableTable getVariableTable(AssetQuerySandbox box, Set ignored,
                                                 VariableTable extraVars, VariableTable runtimeVars,
                                                 int mode)
   {
      VariableTable vtable = box.getVariableTable();

      if(vtable == null) {
         return null;
      }

      vtable = vtable.clone();

      if(runtimeVars != null) {
         try {
            vtable.addAll(runtimeVars);
         }
         catch(Exception ignore) {
         }
      }

      XUtil.copyDBCredentials((XPrincipal) box.getUser(), vtable);

      if(ignored != null) {
         for(Object name : ignored) {
            vtable.remove(name + "");
         }
      }

      if(box.getAdditionalVariableProvider() != null) {
         vtable.put("additionalVarProvider", true);
      }

      try {
         vtable.addAll(extraVars);
      }
      catch(Exception ex) {
         LOG.warn("failed to merge variable", ex);
      }

      // a variable expression is written by end users, run it restricted (bug #77396)
      boolean restricted = FormulaContext.isRestricted();

      // execute expression values
      try {
         FormulaContext.setRestricted(true);
         Enumeration<String> keys = vtable.keys();

         while(keys.hasMoreElements()) {
            String key = keys.nextElement();
            Object val = vtable.get(key);

            if(val instanceof ExpressionValue expressionValue) {
               if(expressionValue.getType().equals(ExpressionValue.JAVASCRIPT)) {
                  ScriptEnv senv = box.getScriptEnv();
                  // in pool mode the shared scope is never given a query's mode (bug #76960),
                  // so the script gets a view with the query's mode (bug #77123)
                  AssetQueryScope scope = box.isScriptPoolMode() ?
                     box.getScope().queryView(box.getVariableTable(), mode) : box.getScope();
                  Object result = senv.exec(senv.compile(expressionValue.getExpression()),
                                            scope, null, null);
                  vtable.put(key, result);
               }
            }
         }
      }
      catch(Exception ex) {
         LOG.debug("Failed execute expression values", ex);
      }
      finally {
         FormulaContext.setRestricted(restricted);
      }

      return vtable;
   }

   /**
    * Get the data cache.
    * @return the data cache.
    */
   public static AssetDataCache getCache() {
      return ConfigurationContext.getContext().getSpringBean(AssetDataCache.class);
   }

   @PostConstruct
   public void initAfterCreate() {
      dataSourceRegistry.addRefreshedListener(registryListener);
      dataSourceRegistry.addModifiedListener(registryListener);
   }

   @PreDestroy
   public void closeCache() {
      dataSourceRegistry.removeRefreshedListener(registryListener);
      dataSourceRegistry.removeModifiedListener(registryListener);
      clear();
      principalMap.clear();
   }

   /**
    * Returns all valid entries from the local in-memory cache. Used by
    * {@link DistributedTableCacheStore#flushLocalCache()} to replicate data to the distributed
    * store on node shutdown or in response to a {@link TableCacheReplicationRequest} from a new
    * node. Cancelled, changed, or already-evicted entries are excluded.
    */
   public Map<DataKey, CachedTable> getLocalEntries() {
      Map<DataKey, CachedTable> result = new LinkedHashMap<>();

      for(DataKey key : keySet()) {
         // read before the data, so a concurrent put cannot make the data look newer than it is
         long created = getCreationTime(key);
         TableLens data = getCachedData(key, -1);

         if(data != null) {
            result.put(key, new CachedTable(data, created));
         }
      }

      return result;
   }

   /**
    * A table lens and the time its data was cached.
    */
   public record CachedTable(TableLens lens, long created) {
   }

   /**
    * Returns the principal that was active when the given key was cached, or {@code null} if not
    * recorded. Used during distributed cache flush to write to the correct org-scoped storage.
    */
   public Principal getPrincipalForKey(DataKey key) {
      return principalMap.get(key);
   }

   private void recordPrincipal(DataKey key) {
      Principal principal = ThreadContext.getContextPrincipal();

      if(principal != null) {
         principalMap.put(key, principal);
      }
   }

   private final java.beans.PropertyChangeListener registryListener = evt -> clearCache();

   /**
    * <p>This method should be invoked prior to executing a query if the cache is active.
    * <p>Following execution, {@link AssetDataCache#markExecutingFinished} should be called to
    * notify any waiting threads.
    *
    * <p>This method has three principal execution paths:
    *
    *<ol>
    *    <li>Table lens is already in cache and is immediately returned.
    *
    *    <li>Table lens is not in cache and is not being executed. Mark the data key as executing
    *    and return null.
    *
    *    <li>Table lens is not in cache and is being executed. Wait until execution is finished or
    *    timeout occurs. Attempt to retrieve table lens from cache when finished waiting.
    *</ol>
    *
    * @param key       the data key for the table lens.
    * @param touchTime touch timestamp of data changes.
    *
    * @return the table lens if in the cache, null otherwise.
    *
    * @throws InterruptedException if this thread is interrupted while waiting.
    */
   TableLens getOrMarkExecutingOrWait(DataKey key, long touchTime)
      throws InterruptedException
   {
      if(key == null) {
         return null;
      }

      // Check cache before locking to avoid needless lock contention.
      TableLens data = getCachedData(key, touchTime);

      if(data != null) {
         return data;
      }

      final Lock lock = dataKeyLocks.get(key);
      boolean locked = true;
      lock.lock();

      try {
         // Need to check cache a second time while guarded inside of the lock to avoid race
         // condition.
         data = getCachedData(key, touchTime);

         // check for distributed cache data
         if(data == null) {
            DistributedTableCacheStore store = distributedTableCacheStoreProvider.getObject();

            if(store.exists(key)) {
               try {
                  CachedTable stored = store.get(key, touchTime);
                  data = stored == null ? null : stored.lens();

                  if(data != null) {
                     put(key, data, -1L, stored.created());

                     // the caller gets a copy, as from the cache (bug #78200)
                     if(data instanceof TableFilter2) {
                        data = ((TableFilter2) data).clone();
                     }
                  }
               }
               catch(Exception e) {
                  LOG.warn("Failed to load table lens from distributed table cache store", e);
                  remove(key);
               }
            }
         }

         if(data != null) {
            return data;
         }

         if(isExecuting(key)) {
            // the executing owner is this thread when a table's build reads itself, e.g. a
            // formula column naming its own table; nothing can end that wait (bug #78283)
            if(executingOwners.get(key) == Thread.currentThread()) {
               throw new CircularTableReferenceException(null);
            }

            final DataKey executingKey = getExecutingKey(key);

            synchronized(executingKey) {
               lock.unlock();
               locked = false;

               try {
                  final Instant timeout = Instant.now().plus(EXECUTION_WAITING_TIMEOUT);

                  do {
                     executingKey.wait(EXECUTION_WAIT_TIME.toMillis());
                  }
                  while(isExecuting(executingKey) && Instant.now().isBefore(timeout));
               }
               catch(InterruptedException e) {
                  LOG.error("Interrupted while waiting for executing key: {}", key);
                  throw e;
               }
               catch(Exception e) {
                  LOG.error("Exception occurred while waiting on executing key: {}", key);
                  throw e;
               }
            }

            data = getCachedData(executingKey, touchTime);

            if(data == null) {
               LOG.info("TableLens was null after waiting on an executor.");
            }
         }
         else {
            markExecuting(key);
         }
      }
      finally {
         if(locked) {
            lock.unlock();
         }
      }

      return data;
   }

   /**
    * Remove a data key from the executing set and notify threads that may be listening on the key.
    *
    * @param key the data key to mark finished.
    */
   void markExecutingFinished(DataKey key) {
      if(key == null) {
         return;
      }

      final Lock lock = dataKeyLocks.get(key);
      lock.lock();

      try {
         final DataKey executingKey = getExecutingKey(key);

         if(executingKey != null) {
            synchronized(executingKey) {
               unmarkExecuting(executingKey);
               executingKey.notifyAll();
            }
         }
      }
      finally {
         lock.unlock();
      }
   }

   /**
    * Check if contains mv.
    */
   private static boolean containsMV(TableAssembly table) {
      if(table == null) {
         return false;
      }

      RuntimeMV rinfo = table.getRuntimeMV();

      if(rinfo != null) {
         return true;
      }

      if(!(table instanceof ComposedTableAssembly)) {
         return false;
      }

      ComposedTableAssembly ctable = (ComposedTableAssembly) table;
      TableAssembly[] tables = ctable.getTableAssemblies(false);

      for(int i = 0; tables != null && i < tables.length; i++) {
         boolean contained = containsMV(tables[i]);

         if(contained) {
            return true;
         }
      }

      return false;
   }

   /**
    * Add all the used materialized views to table lens. In this way
    * we could clear the cached table lens when new data arrives.
    */
   private static boolean resetMV(TableAssembly table, TableFilter2 data) {
      RuntimeMV rinfo = table == null ? null : table.getRuntimeMV();
      String mvname = rinfo == null ? null : rinfo.getMV();

      if(mvname != null && mvname.length() > 0) {
         data.setMV(mvname);
         return true;
      }

      if(!(table instanceof ComposedTableAssembly)) {
         return false;
      }

      ComposedTableAssembly ctable = (ComposedTableAssembly) table;
      TableAssembly[] tables = ctable.getTableAssemblies(false);

      for(int i = 0; tables != null && i < tables.length; i++) {
         boolean success = resetMV(tables[i], data);

         if(success) {
            return true;
         }
      }

      return false;
   }

   /**
    * Create an asset data cache.
    */
   public AssetDataCache(DataSourceRegistry dataSourceRegistry,
                         ObjectProvider<DistributedTableCacheStore> distributedTableCacheStoreProvider)
   {
      this.dataSourceRegistry = dataSourceRegistry;
      this.distributedTableCacheStoreProvider = distributedTableCacheStoreProvider;
      // registering applies query.cache.limit and query.cache.timeout, and keeps this
      // cache in sync when they are changed later
      QueryCacheSettings.register(this);

      // default 6 threads per cpu for viewsheet might execute many queries
      pool = new ThreadPool(
         "AssetData", 6, "assetData.thread.count", 2);
      LOG.debug(
         "Max number of asset data cache processors: {}, {}",
         pool.getSoftLimit(), pool.getHardLimit());
   }

   /**
    * Remove all entries from the cache.
    */
   @Override
   public synchronized void clear() {
      for(DataKey key : keySet()) {
         TableFilter2 data = (TableFilter2) get(key);

         if(data != null) {
            data.dispose2();
         }
      }

      super.clear();
   }

   /**
    * Get the data.
    * @param id the specified box id, null if nonexistent.
    * @param table the specified table.
    * @param box the specified asset query sandbox.
    * @param ignoredVars ignored variables.
    * @param mode the specified mode.
    * @param limit true to check query time limitations.
    * @param ts touch timestamp of data changes.
    * @param qmgr the specified query manager.
    */
   private TableLens getData0(String id, TableAssembly table,
                              AssetQuerySandbox box, Set ignoredVars,
                              int mode, boolean limit,
                              long ts, QueryManager qmgr)
      throws Exception
   {
      DataKey key = null;
      long mvTime = 0L; // MV creation time if the MV query ran for this data (bug #83868)
      // taken before the query runs or is waited for, a cancel of the caller since is its own
      TableFilter2.Reader reader = new TableFilter2.Reader(
         isScheduler(box, box == null ? null : box.getVariableTable()),
         box == null ? null : box.getQueryManager(), qmgr);

      try {
         if(table != null) {
            table.update();
         }

         int hcnt = hits.get();
         int nhcnt = noHits.get();
         int acnt = hcnt + nhcnt;

         // turn off cache if could not hit
         if(cache && acnt > 500 && (hcnt / (double) acnt < 0.1)) {
            cache = false;
         }

         key = cache ? getCacheKey(table, box, ignoredVars, mode, false) : null;
      }
      catch(Exception ex) {
         // cache is not allowed
         LOG.debug("Failed to get cached data", ex);
      }

      if(!cache) {
         long now = System.currentTimeMillis();

         // reset cache every 5 minutes
         if(now - lts >= 300000) {
            lts = now;
            hits.set(0);
            noHits.set(0);
            cache = true;
         }
      }

      // only runtime mode will be cached
      TableLens data = key == null ? null : getOrMarkExecutingOrWait(key, ts);

      // ignore table not attempted on cache (e.g. mirror, embedded)
      if(key != null) {
         if(data != null) {
            hits.incrementAndGet();
         }
         else {
            noHits.incrementAndGet();
         }
      }

      // clear cached data if data changed or not completed
      if(data instanceof TableFilter2) {
         TableFilter2 data2 = (TableFilter2) data;

         if(data2.isChanged()) {
            data = null;
            ts = System.currentTimeMillis();
         }
      }

      if(isDebugData()) {
         data = null;
      }

      if(data != null) {
         final String tableName = table == null ? "null" : table.getAbsoluteName();
         LOG.debug("Using cached result set: {} rows: {}", tableName, data.getRowCount());

         if(data instanceof TableFilter2 cached) {
            DataReadTime.add(cached.getReadTime());
         }
      }
      else {
         Processor processor = null;
         DataReadTime reads = DataReadTime.current();

         try {
            processor = new Processor(id, table, mode, box, qmgr, limit,
                                      ts, lockEntries.get(), XUtil.VS_ASSEMBLY.get(),
                                      Thread.currentThread());
            addProcessor(id, processor);
            pool.add(processor);
            processor.join(); // waiting until data is executed
            List<Exception> exceptions = processor.getExceptions();

            // copy exceptions from thread pool thread to parent thread
            if(exceptions != null && !exceptions.isEmpty()) {
               List<Exception> mexcepts = WorksheetService.ASSET_EXCEPTIONS.get();

               if(mexcepts != null) {
                  mexcepts.addAll(exceptions);
               }
            }

            // copy errors from thread pool thread to parent thread
            List<?> errors = processor.getErrors();

            if(errors != null && !errors.isEmpty()) {
               List<Object> merrors = (List<Object>) AssetRepository.ASSET_ERRORS.get();

               if(merrors != null) {
                  merrors.addAll(errors);
               }
            }

            UserMessage userMessage = processor.getUserMessage();
            Tool.addUserMessage(userMessage);

            Exception ex = processor.getException();

            if(ex != null) {
               throw ex;
            }

            data = processor.getData();
            mvTime = processor.getMVTime();

            if(reads != null) {
               reads.addAll(processor.getReads());
            }

            if(userMessage == null) {
               userMessage = processor.getUserMessage();
               Tool.addUserMessage(userMessage);
            }

            if(key != null && data != null) {
               if(data instanceof TableFilter2) {
                  data = (TableLens) ((TableFilter2) data).clone();
                  // the copy the cache keeps belongs to no reader
                  ((TableFilter2) data).setReader(null);
               }
               else {
                  data = new TableFilter2(data);
               }

               resetMV(table, (TableFilter2) data);
               ((TableFilter2) data).setReadTime(processor.getReads().get());

               if(mvTime > 0) {
                  ((TableFilter2) data).setMVTime(mvTime);
               }

               // a result that came with an error message is not cached: a cache hit does not
               // replay the message, and the user would see the bad result without the
               // reason (bug #81091)
               if(!processor.isProducedError()) {
                  put(key, data, key.getTimeout());
                  putDependence(key, table);
               }
            }
         }
         finally {
            if(processor != null) {
               removeProcessor(id, processor);
            }

            if(key != null) {
               markExecutingFinished(key);
            }
         }
      }

      if(key != null && (data instanceof TableFilter2)) {
         TableFilter2 filter = ((TableFilter2) data).clone();
         filter.setReader(reader);
         data = filter;
      }

      recordFetch(table, box, data, mvTime);
      return data;
   }

   /**
    * Remember when the data of a table was fetched (bug #83868). A cached result brings the
    * time its query ran, an MV table counts its MV creation time. The record is also kept for
    * the viewsheet assembly that asked, so it is found whatever the table is called.
    */
   static void recordFetch(TableAssembly table, AssetQuerySandbox box, TableLens data,
                           long mvTime)
   {
      if(table == null || box == null || data == null) {
         return;
      }

      // the MV time travels with the result, so a cache hit knows it was an MV result
      if(mvTime <= 0 && data instanceof TableFilter2) {
         mvTime = ((TableFilter2) data).getMVTime();
      }

      if(mvTime <= 0) {
         RuntimeMV rinfo = AssetQuery.getChosenMV(table, box);
         mvTime = rinfo == null ? 0L : rinfo.getMVLastUpdateTime();
      }

      // embedded and snapshot data has no fetch, a table built only on them neither.
      // An MV built on such a table is a real snapshot with its own time, so it is kept.
      if(mvTime <= 0 && !DataFreshnessTracker.hasQuery(table)) {
         return;
      }

      boolean mv = mvTime > 0;
      long time = mv ? mvTime :
         data instanceof TableFilter2 ? ((TableFilter2) data).getTimestamp() :
         System.currentTimeMillis();

      box.recordFetch(table.getName(), time, mv);
      box.recordAssemblyFetch(XUtil.VS_ASSEMBLY.get(), time, mv);
   }

   /**
    * Add processor.
    */
   private synchronized void addProcessor(String id, Processor proc) {
      if(id == null) {
         return;
      }

      List<Processor> list = pmap.computeIfAbsent(id, k -> new ArrayList<>());
      list.add(proc);
   }

   /**
    * Remove processor.
    */
   private synchronized void removeProcessor(String id, Processor proc) {
      if(id == null) {
         return;
      }

      List<Processor> list = pmap.get(id);

      if(list != null) {
         list.remove(proc);

         if(list.isEmpty()) {
            pmap.remove(id);
         }
      }
   }

   /**
    * Cancel the pending queries for id.
    */
   private void cancel0(String id, boolean force) {
      if(id == null) {
         return;
      }

      List<Processor> list;

      synchronized(this) {
         list = pmap.remove(id);
      }

      if(list == null) {
         return;
      }

      // remove the pending processors from thread pool
      for(Processor proc : list) {
         if(force || proc.isCancelable()) {
            proc.complete();
            pool.remove(proc);
         }
      }
   }

   /**
    * Mark {@code key} as executing. This should only be called if the caller is sure that the
    * equivalent key is not already marked.
    *
    * @param key the key to mark executing.
    */
   private void markExecuting(DataKey key) {
      final DataKey keyInSet = executings.putIfAbsent(key, key);

      if(keyInSet != null) {
         final String message = String.format(
            "Attempted to overwrite data key in executing set: %s", key);
         throw new IllegalStateException(message);
      }

      executingOwners.put(key, Thread.currentThread());
   }

   private void unmarkExecuting(DataKey key) {
      executings.remove(key);
      executingOwners.remove(key);
   }

   /**
    * @param key the equivalent key to get the executing object reference of.
    *
    * @return the specific key object reference in {@code executings} equal to {@code key} if it
    * exists, null otherwise.
    */
   private DataKey getExecutingKey(DataKey key) {
      return executings.get(key);
   }

   private boolean isExecuting(DataKey key) {
      return executings.containsKey(key);
   }

   /**
    * Data Processor.
    */
   private static class Processor extends ThreadPool.AbstractContextRunnable {
      Processor(String id, TableAssembly table, int mode,
                AssetQuerySandbox box, QueryManager mgr, boolean limit,
                long ts, LockHolder lockHolder, String vsobj, Thread parent)
      {
         super();

         this.id = id;
         this.table = table;
         this.mode = mode;
         this.box = box;
         this.qmgr = mgr;
         this.limit = limit;
         this.ts = ts;
         this.created = System.currentTimeMillis();
         this.lockHolder = lockHolder;
         this.vsobj = vsobj;
         this.parentThread = parent;
         this.messageContext = MessageContextHolder.getMessageAttributes();
      }

      protected boolean isCancelable() {
         return qmgr != null ? qmgr.isCancelable() : true;
      }

      /**
       * Get context id, used for log(log_pending), most case, it is the
       * report id or viewsheet id.
       */
      @Override
      public String getContextID() {
         return id;
      }

      @Override
      public void run() {
         if(completed) {
            return;
         }

         // the query reads the session parameter and property names for its keys and scripts
         PermissionRequestScope.Handle scope = PermissionRequestScope.open();
         reads = DataReadTime.begin();

         try {
            // share same LockHolder for current thread and parent thread
            getCache().lockEntries.set(lockHolder);
            XUtil.VS_ASSEMBLY.set(vsobj);

            // if this query is cancelled by query manager, to execute the query
            // is meaningless. Here we avoid executing it to save memory and cpu
            if(qmgr != null) {
               long lastCancelled = qmgr.lastCancelled();

               if(lastCancelled > created) {
                  return;
               }
            }

            // initialize thread local variables
            WorksheetService.ASSET_EXCEPTIONS.set(new ArrayList<>());
            AssetRepository.ASSET_ERRORS.set(new ArrayList<>());
            XUtil.QUERY_INFOS.set(new ArrayList<>());
            MessageContextHolder.setMessageAttributes(messageContext);
            String asset = table.getProperty("assetName");

            // initialize thread local variable for session manager
            if(MonitorLevelService.getMonitorLevel() > 0 && asset != null) {
               List<String> infos = XUtil.QUERY_INFOS.get();
               infos.add(0, asset);
            }

            processorThread.set(true);
            ThreadContext.inheritSession(parentThread);
            PostProcessor.setCreatingMV(box.isCreatingMV());
            errorCountAtStart = Tool.getErrorMessageCount();
            run0();
         }
         catch(Exception ex) {
            throwable = ex;
         }
         catch(Throwable ex) {
            throwable = new RuntimeException(ex);
         }
         finally {
            reads.endApart();
            scope.close();
            processorThread.set(false);
            // publish the results before signalling the joined caller, which reads them
            // right after join() returns (bug #77188)
            try {
               getCache().lockEntries.remove();
               exceptions = WorksheetService.ASSET_EXCEPTIONS.get();
               errors = (List<Object>) AssetRepository.ASSET_ERRORS.get();
               userMessage = Tool.getUserMessage();
               // counted, not read from the message, which can be a leftover on this thread
               producedError = Tool.getErrorMessageCount() != errorCountAtStart;
            }
            catch(RuntimeException ex) {
               LOG.warn("Failed to collect the asset query user messages", ex);
               Tool.clearUserMessage();
            }
            finally {
               complete();
            }

            // release thread local variables to avoid memory leak
            WorksheetService.ASSET_EXCEPTIONS.set(new ArrayList<>());
            AssetRepository.ASSET_ERRORS.set(new ArrayList<>());
            XUtil.QUERY_INFOS.set(new ArrayList<>());
            XUtil.VS_ASSEMBLY.set(null);
            MessageContextHolder.setMessageAttributes(null);
            PostProcessor.setCreatingMV(false);
         }
      }

      private void run0() throws Exception {
         if(completed) {
            return;
         }

         // a table that asks for every row (the Date field's MIN/MAX, Bug #85437) is read with
         // no max rows cut on this thread only; the key of the data includes the table
         if("true".equals(table.getProperty(XQuery.HINT_IGNORE_MAX_ROWS))) {
            PreAssetQuery.withoutMaxRows(box, () -> {
               run1();
               return null;
            });
            return;
         }

         run1();
      }

      private void run1() throws Exception {
         AssetQuery query = AssetQuery.createAssetQuery(table, mode, box, false, ts, true, false);
         mvTime = query instanceof MVAssetQuery ? ((MVAssetQuery) query).getMVTime() : 0L;
         query.setTimeLimited(limit);
         query.setQueryManager(qmgr);
         VariableTable vtable = new VariableTable();

         // queries for wizard recommendation algorithm should using
         // the data without applying variables.
         if(id == null || id.indexOf(WizardDataExecutor.CACHE_ID_PREFIX) == -1) {
            vtable = getVariableTable(box, null, null, null, mode);
         }

         // if this query is cancelled by query manager, to execute the query
         // is meaningless. Here we avoid executing it to save memory and cpu
         if(qmgr != null) {
            long lastCancelled = qmgr.lastCancelled();

            if(lastCancelled > created) {
               return;
            }
         }

         data = query.getTableLens(vtable == null ? new VariableTable() : vtable);

         if(data == null) {
            // the query may have been cancelled by query manager while getTableLens() was
            // running, in which case it returns null instead of throwing. treat that the
            // same as the early-cancellation check above instead of reporting a hard error.
            if(qmgr != null && qmgr.lastCancelled() > created) {
               return;
            }

            if((box != null && box.getViewsheetSandbox() != null &&
               box.getViewsheetSandbox().isScheduleAction()) || (vtable != null &&
               Boolean.TRUE.equals(vtable.get("__is_scheduler__"))))
            {
               throw new Exception("Failed to execute query for " + table.getAbsoluteName());
            }
         }

         else {
            data = AssetQuery.shuckOffFormat(data);

            /* @by larryl not sure why this is necessary. it would cause this method to
            block until sub tables are finished in case of SummaryFilter/SortFilter
            // here call moreRows() to force data to be ready
            if(!isReportData() && !(data instanceof DFWrapper &&
                                    ((DFWrapper) data).isSparkProcessing()))
            {
               data.moreRows(1);
            }
            */
         }
      }

      public void complete() {
         synchronized(lock) {
            completed = true;
            lock.notifyAll();
         }
      }

      public void join() {
         boolean interrupted = false;

         synchronized(lock) {
            while(!completed) {
               try {
                  lock.wait(10000);
               }
               catch(InterruptedException ex) {
                  // keep waiting for the data, but don't lose the caller's interrupt
                  // (bug #78135)
                  interrupted = true;
               }
            }
         }

         if(interrupted) {
            Thread.currentThread().interrupt();
         }
      }

      public TableLens getData() {
         return data;
      }

      /**
       * Get the MV creation time if the MV query was chosen for this run, 0 otherwise.
       */
      public long getMVTime() {
         return mvTime;
      }

      /**
       * Get what the query read, for the reader that joined it.
       */
      public DataReadTime getReads() {
         return reads;
      }

      private volatile long mvTime = 0L;
      private volatile DataReadTime reads;

      /**
       * Get the uncaught exception.
       */
      public Exception getException() {
         return throwable;
      }

      /**
       * Get the caught asset exceptions.
       */
      public List<Exception> getExceptions() {
         return exceptions;
      }

      /**
       * Get the cached asset errors.
       */
      public List<Object> getErrors() {
         return errors;
      }

      /**
       * Get the cached user message.
       */
      public UserMessage getUserMessage() {
         return userMessage;
      }

      /**
       * Check if the query produced an error level user message.
       */
      public boolean isProducedError() {
         return producedError;
      }

      private final Object lock = new Object();
      private Exception throwable;
      private boolean completed;
      private String id;
      private TableLens data;
      private TableAssembly table;
      private int mode;
      private AssetQuerySandbox box;
      private QueryManager qmgr;
      private boolean limit;
      private long ts;
      private long created;
      private LockHolder lockHolder;
      private List<Exception> exceptions;
      private List<Object> errors;
      private UserMessage userMessage;
      private long errorCountAtStart;
      private volatile boolean producedError;
      private String vsobj;
      private Thread parentThread;
      private final MessageAttributes messageContext;
   }

   /**
    * Monitoring the data cache.
    */
   public static void monitor(boolean monitoring) {
      getCache().monitor0(monitoring);
   }

   private void putDependence(DataKey key, TableAssembly table) {
      String source = table.getSource();

      // if bound to query
      if(source != null) {
         dependenceMap.put(key, source);
      }
      // this is for handling dependency from embedded table to vs assembly.
      // see comments is removeCachedDependence()
      else if(table instanceof MirrorTableAssembly) {
         TableAssembly child = ((MirrorTableAssembly) table).getTableAssembly();

         if(child != null) {
            dependenceMap.put(key, child.getAssemblyEntry() + "");
         }
         else {
            dependenceMap.put(key, table.getAssemblyEntry() + "");
         }
      }
      // having an entry for key means the data is valid.
      else {
         dependenceMap.put(key, table.getAssemblyEntry() + "");
      }
   }

   public static boolean isProcessorThread() {
      return processorThread.get();
   }

   @Override
   protected synchronized CacheEntry<DataKey, TableLens> put(DataKey key, TableLens data,
                                                             long timeout, long created)
   {
      CacheEntry<DataKey, TableLens> entry = super.put(key, data, timeout, created);
      lockEntries.get().monitor(entry);
      recordPrincipal(key);
      return entry;
   }

   @Override
   protected boolean isOutOfDate(CacheEntry<DataKey, TableLens> entry) {
      return super.isOutOfDate(entry) &&
         (!lockEntries.get().isMonitoring() || entry.counter() == 0);
   }

   @Override
   protected boolean touchEntry(CacheEntry<DataKey, TableLens> entry) {
      super.touchEntry(entry);
      lockEntries.get().monitor(entry);
      return true;
   }

   @Override
   protected boolean demote(CacheEntry<DataKey, TableLens> entry) {
      // clean up when corresponding entry removed from cache
      dependenceMap.remove(entry.getKey());
      principalMap.remove(entry.getKey());
      return super.demote(entry);
   }

   private void monitor0(boolean monitoring) {
      lockEntries.get().monitor(monitoring);
   }

   private static class LockHolder {
      public void monitor(boolean monitoring) {
         if(!monitoring) {
            for(CacheEntry<DataKey, TableLens> entry : entries) {
               entry.getAndDecrement();
            }

            entries.clear();
         }

         this.monitoring = monitoring;
      }

      public boolean isMonitoring() {
         return this.monitoring;
      }

      public void monitor(CacheEntry<DataKey, TableLens> entry) {
         if(monitoring) {
            entry.getAndIncrement();
            entries.add(entry);
         }
      }

      private boolean monitoring = false;
      private final List<CacheEntry<DataKey, TableLens>> entries = new ArrayList<>();
   }

   private final DataSourceRegistry dataSourceRegistry;
   private final ObjectProvider<DistributedTableCacheStore> distributedTableCacheStoreProvider;

   private boolean cache = true;
   private long lts = System.currentTimeMillis();

   private final Map<DataKey, DataKey> executings = new ConcurrentHashMap<>();
   private final Map<DataKey, Thread> executingOwners = new ConcurrentHashMap<>();
   private final Striped<Lock> dataKeyLocks = Striped.lazyWeakLock(256);
   private final Map<String, List<Processor>> pmap = new HashMap<>();
   // key -> source (e.g. data source name)
   // if a key doesn't exist in dependenceMap (removed), then its cache is invalid.
   private final Map<DataKey, String> dependenceMap = new ConcurrentHashMap<>();
   // key -> principal active when the entry was cached (for org-scoped distributed store writes)
   private final Map<DataKey, Principal> principalMap = new ConcurrentHashMap<>();
   private final ThreadPool pool;
   private final AtomicInteger hits = new AtomicInteger();
   private final AtomicInteger noHits = new AtomicInteger();
   private final ThreadLocal<LockHolder> lockEntries = ThreadLocal.withInitial(LockHolder::new);
   private static final Duration EXECUTION_WAITING_TIMEOUT = Duration.ofMinutes(10);
   private static final Duration EXECUTION_WAIT_TIME = Duration.ofSeconds(5);
   private static final ThreadLocal<Boolean> processorThread =
      ThreadLocal.withInitial(() -> Boolean.FALSE);
   private static final Logger LOG = LoggerFactory.getLogger(AssetDataCache.class);

}
