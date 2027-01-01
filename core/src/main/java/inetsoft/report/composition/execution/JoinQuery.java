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

import inetsoft.uql.erm.vpm.VpmProcessor;
import inetsoft.report.TableLens;
import inetsoft.report.composition.QueryTreeModel.QueryNode;
import inetsoft.report.composition.WorksheetService;
import inetsoft.report.filter.ColumnMapFilter;
import inetsoft.report.internal.Util;
import inetsoft.report.internal.XNodeMetaTable;
import inetsoft.report.lens.*;
import inetsoft.sree.SreeEnv;
import inetsoft.uql.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.*;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.jdbc.*;
import inetsoft.uql.path.XSelection;
import inetsoft.uql.util.XUtil;
import inetsoft.util.*;
import inetsoft.util.log.LogLevel;
import inetsoft.util.script.JavaScriptEngine;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;
import java.util.concurrent.*;

/**
 * Join query executes a join table assembly.
 *
 * @version 8.0
 * @author InetSoft Technology Corp
 */
public class JoinQuery extends AssetQuery {
   /**
    * Create an asset query.
    */
   public JoinQuery(int mode, AssetQuerySandbox box, AbstractJoinTableAssembly table,
                    boolean stable, boolean metadata, long ts)
      throws Exception
   {
      super(mode, box, stable, metadata);

      this.table = table;
      this.table.update();
      tables = table.getTableAssemblies(true);
      this.queries = new AssetQuery[tables.length];
      List<String> sqlCols = getSQLExpressions();

      for(int i = 0; i < queries.length; i++) {
         queries[i] = AssetQuery.createAssetQuery(
            tables[i], fixSubQueryMode(mode), box, true, ts, false, metadata);
         queries[i].setSubQuery(true);
         queries[i].setJoinSubTable(true);
         queries[i].plan = this.plan;
         queries[i].parentSQLExpressions.addAll(sqlCols);
      }

      colset = new HashSet<>();
   }

   /**
    * Get the table assembly to be executed.
    * @return the table assembly.
    */
   @Override
   protected TableAssembly getTable() {
      return table;
   }

   /**
    * get the table assemblies of the query.
    * @return table assemblies
    */
   private TableAssembly[] getTableAssemblies() {
      if(this.queries == null) {
         return this.table.getTableAssemblies(true);
      }

      TableAssembly[] assemblies = new TableAssembly[this.queries.length];

      for(int i = 0; i < this.queries.length; i++) {
         assemblies[i] = this.queries[i].getTable();
      }

      return assemblies;
   }

   /**
    * {@inheritDoc}
    */
   @Override
   public XMetaInfo getXMetaInfo(ColumnRef column, ColumnRef original) {
      DataRef ref = getRefForXMetaInfo(column);

      if(!(ref instanceof AttributeRef)) {
         return null;
      }

      AttributeRef attr = (AttributeRef) ref;
      String tname = attr.getEntity();

      for(int i = 0; i < tables.length; i++) {
         if(tables[i].getName().equals(tname)) {
            ColumnSelection cols = tables[i].getColumnSelection(true);
            ColumnRef column1 = null;
            ColumnRef column2 = null;

            for(int j = 0; j < cols.getAttributeCount(); j++) {
               ColumnRef tcolumn = (ColumnRef) cols.getAttribute(j);

               if(attr.getAttribute().equals(tcolumn.getAlias())) {
                  column1 = tcolumn;
                  break;
               }

               if(attr.getAttribute().equals(tcolumn.getAttribute())) {
                  column2 = tcolumn;
               }
            }

            ColumnRef tcolumn = column1 != null ?  column1 : column2;
            XMetaInfo info = tcolumn == null ? null : queries[i].getXMetaInfo(tcolumn, original);
            return fixMetaInfo(info, tcolumn, column, queries[i]);
         }
      }

      return null;
   }

   /**
    * Check if the source is mergeable.
    * @return <tt>true</tt> if mergeable, <tt>false</tt> otherwise.
    */
   @Override
   protected boolean isSourceMergeable() throws Exception {
      if(sourceMergeable != null) {
         return sourceMergeable;
      }

      sourceMergeable = computeIsSourceMergeable();
      return sourceMergeable;
   }

   private boolean computeIsSourceMergeable() throws Exception {
      if(!super.isSourceMergeable()) {
         return false;
      }

      String source = table.getSource();

      if(source == null) {
         return notMergeable(MergeReason.ofSources(tables, "join"));
      }

      Object datasource0 = null;

      // @by stephenwebster, For bug1434053039968
      // Obtain the SQLHelper without the use of the Uniform SQL, which seemed
      // to cause an infinite loop.  Instead do the needful work to obtain the
      // the SQLHelper through the current query's datasource.
      JDBCQuery q1 = nquery == null ? queries[0].getQuery() : nquery;
      SQLHelper helper =
         q1 == null ? new SQLHelper() :
            SQLHelper.getSQLHelper(q1.getDataSource());
      boolean noMaxRows = !helper.supportsOperation(SQLHelper.MAXROWS);
      boolean noFullOuter = !helper.supportsOperation(SQLHelper.FULL_OUTERJOIN);
      int joinMaxrows = Integer.parseInt(SreeEnv.getProperty("join.table.maxrows", "0"));

      // fix Bug #56358, for unity mongo driver,
      // join support has issue when join query left and right table name contains quote.
      if("mongo".equals(helper.getSQLHelperType()) && queries != null) {
         for(int i = queries.length - 1; i >= 0; i--) {
            AssetQuery query = queries[i];

            if(query == null || query.getTable() == null) {
               continue;
            }

            String tableName = query.getTable().getName();

            if(!Tool.equals(tableName, XUtil.quoteName(tableName, helper))) {
               return false;
            }
         }
      }

      if(!helper.supportsOperation(SQLHelper.FROM_SUBQUERY)) {
         return notMergeable(new MergeReason("join.subquery", null));
      }

      for(int i = 0; i < queries.length; i++) {
         if(!queries[i].isQueryMergeable(true)) {
            return notMergeable(MergeReason.ofChild("join", tables[i]));
         }

         JDBCQuery query = queries[i].getQuery();

         if(i == 0) {
            datasource0 = query.getDataSource();
         }
         else if(!Tool.equals(datasource0, query.getDataSource())) {
            return notMergeable(MergeReason.ofDataSources("join", tables[0], tables[i]));
         }

         if(noMaxRows) {
            boolean tableLimit = queries[i].getDefinedMaxRows(false) > 0;

            if(tableLimit || joinMaxrows > 0) {
               String name = tables[i].getName();
               String suggestion = tables[i].getMaxRows() > 0 ? "join.removeMaxRows" : null;
               return notMergeable(tableLimit ?
                  new MergeReason("join.maxRows", suggestion, name) :
                  new MergeReason("join.serverMaxRows", null));
            }
         }

         String ltable = tables[i].getName();

         for(int k = i + 1; k < tables.length; k++) {
            String rtable = tables[k].getName();
            TableAssemblyOperator top = table.getOperator(ltable, rtable);

            if(top == null) {
               continue;
            }

            if(top.isMergeJoin()) {
               return notMergeable(new MergeReason("join.mergeJoin", null));
            }
            else if(top.isFullJoin() && noFullOuter) {
               return notMergeable(new MergeReason("join.fullOuter", null, ltable, rtable));
            }
         }
      }

      return true;
   }

   /**
    * Get the post process base table.
    * @param vars the specified variable table.
    * @return the post process base table of the query.
    */
   @Override
   protected TableLens getPostBaseTableLens(final VariableTable vars)
      throws Exception
   {
      TableLens lens = getPostBaseTableLens0(vars);
      boolean metaView = AssetQuerySandbox.isDesignMode(mode);
      boolean detailView = !getAggregateInfo().isEmpty() && !getTable().isAggregate();

      if(metaView || detailView) {
         return lens;
      }

      ColumnSelection privateCols = getTable().getColumnSelection(false);
      ColumnSelection publicCols = getTable().getColumnSelection(true);
      ColumnSelection cols = lens.getColCount() == publicCols.getAttributeCount() ?
         publicCols : privateCols;
      Set<Integer> colMap = new LinkedHashSet<>();
      ColumnIndexMap columnIndexMap = new ColumnIndexMap(lens);

      // since column orders of the join table are desided by the sub tables,
      // so arrange the columns as the public columnselection here to make sure columns orders
      // can be applied.
      for(int i = 0; i < cols.getAttributeCount(); i++) {
         DataRef ref = cols.getAttribute(i);
         int idx = AssetUtil.findColumn(lens, ref, false, true, columnIndexMap);

         if(idx < 0 && ref instanceof ColumnRef && ((ColumnRef) ref).getAlias() != null) {
            ref = ((ColumnRef) ref).clone();
            ((ColumnRef) ref).setAlias(null);
            idx = AssetUtil.findColumn(lens, ref, false, true, columnIndexMap);
         }

         if(idx < 0 && ref instanceof ColumnRef && ((ColumnRef) ref).getDataRef() instanceof DateRangeRef) {
            ref = new ColumnRef(((DateRangeRef) ((ColumnRef) ref).getDataRef()).getDataRef());
            idx = AssetUtil.findColumn(lens, ref, false, true, columnIndexMap);
         }

         if(idx >= 0) {
            colMap.add(idx);
         }
      }

      for(int i = 0; i < lens.getColCount(); i++) {
         if(!colMap.contains(i)) {
            colMap.add(i);
         }
      }

      // The filter will hide and also rearrange the columns back to the original order
      lens = new ColumnMapFilter(lens, colMap.stream()
         .mapToInt(Integer::intValue).toArray());

      return lens;
   }

   protected TableLens getPostBaseTableLens0(final VariableTable vars)
      throws Exception
   {
      // @by Bug #75614: when this runs inside a script execution (a worksheet
      // formula/expression column whose script references another table), the
      // calling thread already holds the per-worksheet GraalJS engine lock.
      // Fanning the member queries out to a pool would deadlock: each pool thread
      // blocks on that same engine lock to evaluate its own formula columns while
      // this thread holds it and waits on their results. In that case run the
      // members synchronously on the calling thread, which already holds the
      // (reentrant) lock. Top-level execution is not inside a script, so it is
      // unaffected and still runs in parallel.
      // Note: isScriptThread() is true whenever the caller is inside ANY GraalJS
      // script, not only this worksheet's, so an unrelated in-script caller also
      // takes the serial path. That is intentional (safe over-conservative): it
      // never deadlocks, at a small parallelism cost in that uncommon case.
      // @by Bug #77873: the caller can also hold this worksheet's engine lock outside
      // any exec(): an embedded table's build takes it before the table's monitor when
      // anything it reaches can run script, a sub-query on this table included. Each
      // member query would then wait for that lock on its pool thread exactly as above,
      // so run them on the calling thread in that case too.
      final boolean serial = JavaScriptEngine.isScriptThread() ||
         box != null && box.holdsScriptExecutionLock();
      ThreadPoolExecutor executor = serial ? null :
         (ThreadPoolExecutor) Executors.newFixedThreadPool(5, new GroupedThreadFactory());

      try {
         List<Future<TableLens>> results = new ArrayList<>();
         final List<String> infos = XUtil.QUERY_INFOS.get();
         final List<Exception> exs = WorksheetService.ASSET_EXCEPTIONS.get();
         final Thread currentThread = Thread.currentThread();
         final DataReadTime reads = DataReadTime.current();

         // @by Bug #77248: user messages raised by a sub-query on a pool thread
         // stay in that thread's USER_MESSAGE_LOCAL. Drain them per task and
         // re-add them on the calling thread, as AssetDataCache does for its
         // processor thread. Draining also keeps a reused pool thread from
         // leaking one task's messages into the next task's MessageException.
         final UserMessage[] subMessages = new UserMessage[queries.length];
         // @by Bug #82290: each member writes its own execution hints (max rows, timeout)
         // into the variable table it runs with and reads them back later, so parallel
         // members get their own copies, all taken here before the first one starts.
         final MemberQueryVariables memberVars =
            new MemberQueryVariables(vars, queries.length, !serial);

         // @by Bug #78972: a sub-query's own clean root-cause text (set by
         // XSessionManager.getXNodeTableLens's generic catch(Exception) branch via
         // XNodeMetaTable.LAST_FAILED_QUERY_MESSAGE) is likewise local to the pool
         // thread that ran it. Without draining it here, the MessageException built
         // below from the sub-query's own warning text can still carry the raw,
         // unwrapped exception class name (e.g. "java.sql.SQLSyntaxErrorException: ..."),
         // same reason as subMessages above.
         final String[] subFailureCauses = new String[queries.length];

         for(int qi = 0; qi < queries.length; qi++) {
            final AssetQuery q = queries[qi];
            final int index = qi;
            Callable<TableLens> task = () -> {
               q.setSubQuery(false);
               q.setTimeLimited(isTimeLimited());
               q.setQueryManager(getQueryManager());

               // preserve the caller's sandbox rather than blindly clearing it, so
               // the synchronous (in-script) path does not wipe the sandbox the
               // calling thread still needs. On a fresh pool thread prev is null,
               // so this is equivalent to the previous clear-to-null behavior.
               final AssetQuerySandbox prevBox = WSExecution.getAssetQuerySandbox();
               final DataReadTime prevReads = DataReadTime.use(reads);

               try {
                  WSExecution.setAssetQuerySandbox(box);
                  ThreadContext.inheritSession(currentThread);
                  XUtil.QUERY_INFOS.set(infos);
                  WorksheetService.ASSET_EXCEPTIONS.set(exs);
                  TableLens lens = q.getTableLens(memberVars.get(index));

                  if(lens == null) {
                     UserMessage userMessage = Tool.getUserMessage();

                     if(userMessage != null) {
                        final String msg = userMessage.getMessage();
                        final int level = userMessage.getLevel();
                        final LogLevel logLevel = userMessage.getLogLevel();
                        throw new MessageException(msg, logLevel, true, level);
                     }
                     else {
                        final String errorMessage =
                           Catalog.getCatalog().getString("common.table.getDataFailed");
                        throw new MessageException(errorMessage);
                     }
                  }

                  return AssetQuery.shuckOffFormat(lens);
               }
               finally {
                  WSExecution.setAssetQuerySandbox(prevBox);
                  DataReadTime.restore(prevReads);

                  // the serial path runs on the calling thread, where the
                  // messages already are, so only drain a pool thread
                  if(!serial) {
                     subMessages[index] = Tool.getUserMessage();
                  }

                  // @by Bug #78972: unlike subMessages[] above, this must be captured
                  // unconditionally, including in the serial path. In serial mode every
                  // sub-query's task runs synchronously, one fully finishing before the
                  // next one's own task starts, all on this SAME calling thread -- and
                  // each sub-query's own XSessionManager.getXNodeTableLens call
                  // self-clears this same thread-local slot at its own start
                  // (XSessionManager.java:517). Without capturing it here, a later
                  // sub-query (success or failure) silently overwrites or clears an
                  // earlier sub-query's own clean cause before the result-processing
                  // loop below ever reads it -- unlike subMessages[], which does not need
                  // this because it is read directly off the thread it was raised on.
                  //
                  // Not every sub-query type routes through getXNodeTableLens -- only
                  // BoundQuery does (its sole caller besides AssetQuery itself); a sibling
                  // (EmbeddedQuery, MirrorQuery, RotatedQuery, UnpivotQuery, DataQuery,
                  // MVAssetQuery) never touches this thread-local at all. So a plain .get()
                  // here is not enough: a BoundQuery member's clean cause would otherwise
                  // survive -- unread, unremoved -- to be misread as a LATER, different
                  // member's own cause when that later member is one of those six types and
                  // independently fails too. Remove it immediately after reading, mirroring
                  // XSessionManager's own self-clear-at-entry convention, so a member that
                  // never sets it starts (and is captured) clean rather than inheriting a
                  // neighbor's stale leftover.
                  subFailureCauses[index] = XNodeMetaTable.LAST_FAILED_QUERY_MESSAGE.get();
                  XNodeMetaTable.LAST_FAILED_QUERY_MESSAGE.remove();
               }
            };

            if(serial) {
               // run on the calling thread; FutureTask captures any exception so
               // downstream results.get(i).get() sees identical semantics.
               FutureTask<TableLens> ftask = new FutureTask<>(task);
               ftask.run();
               results.add(ftask);
            }
            else {
               results.add(executor.submit(task));
            }
         }

         TableLens table;

         try {
            table = results.get(0).get();
            memberVars.writeBack(0);
         }
         catch(ExecutionException ex) {
            throw toMessageException(ex, subFailureCauses[0]);
         }
         finally {
            Tool.addUserMessage(subMessages[0]);
         }

         List<String> ids = new ArrayList<>();
         String name = this.tables[0].getName();

         for(int j = 0; j < table.getColCount(); j++) {
            String header = Util.getHeader(table, j).toString();
            String originalIdentifier = table.getColumnIdentifier(j);

            if(Tool.equals(XUtil.getDefaultColumnName(j), header) &&
               (StringUtils.isEmpty(originalIdentifier) || originalIdentifier.endsWith(".")))
            {
               header = "";
            }

            ids.add(name + "." + header);
         }

         TableLens[] lenses = new TableLens[tables.length];
         lenses[0] = table;

         join1:
         for(int i = 1; i < tables.length && i < results.size(); i++) {
            TableLens table2;

            try {
               table2 = results.get(i).get();
               memberVars.writeBack(i);
            }
            catch(ExecutionException ex) {
               throw toMessageException(ex, subFailureCauses[i]);
            }
            finally {
               Tool.addUserMessage(subMessages[i]);
            }

            name = this.tables[i].getName();

            for(int j = 0; j < table2.getColCount(); j++) {
               String header = Util.getHeader(table2, j).toString();
               String originalIdentifier = table2.getColumnIdentifier(j);

               if(Tool.equals(XUtil.getDefaultColumnName(j), header) &&
                  (StringUtils.isEmpty(originalIdentifier) || originalIdentifier.endsWith(".")))
               {
                  header = "";
               }

               ids.add(name + "." + header);
            }

            // at this point, table is the join from 0 to (i-1), and table2 is
            // table at i. Next we find all the join operators from {0..(i-1)} to
            // i.
            String rtable = tables[i].getName();
            Vector<Integer> lcolumns = new Vector<>(); // left column index in table
            Vector<Integer> rcolumns = new Vector<>(); // right column index in table2
            Vector<Integer> joins = new Vector<>(); // join operators
            boolean eqJoin = true; // true if regular equal joins
            int eqOp = XConstants.INNER_JOIN; // join operator for equal joins
            int colOffset = 0; // columns in table 0 - (k - 1)
            lenses[i] = table2;
            // @by davyc, if right table has any operation which is not cross join,
            // we should discard the cross join option, same as DB
            // fix bug1331802914432
            boolean shouldProcess = false;
            boolean crossJoin = true;
            // operators skipped because a join column was not found, as "table.column"
            List<String> skippedColumns = new ArrayList<>();

            for(int k = 0; k < i; colOffset += lenses[k].getColCount(), k++) {
               String ltable = tables[k].getName();
               TableAssemblyOperator top = this.table.getOperator(ltable, rtable);

               if(top == null) {
                  if(i == 1) {
                     eqJoin = false;
                  }

                  continue;
               }

               shouldProcess = true;

               // merge join? create a merged join table
               if(top.isMergeJoin()) {
                  table = new MergedJoinTableLens(table, table2);
                  continue join1;
               }
               // cross join? create a cross join table
               else if(top.isCrossJoin()) {
                  continue;
                  // table = new CrossJoinTableLens(table, table2);
                  // continue join1;
               }
               // ignore filtering? just create a cross join table
               else if(box.isIgnoreFiltering()) {
                  table = PostProcessor.crossJoin(table, table2);

                  // make sure the table doesn't get too big
                  table = PostProcessor.maxrows(table, 5000);
                  continue join1;
               }

               crossJoin = false;

               // create a join table
               TableAssemblyOperator.Operator[] ops = top.getOperators();

               for(TableAssemblyOperator.Operator op : ops) {
                  int type = op.getOperation();
                  DataRef lcolumn = op.getLeftAttribute();
                  DataRef rcolumn = op.getRightAttribute();
                  int lindex = AssetUtil.findColumn(lenses[k], lcolumn);
                  int rindex = AssetUtil.findColumn(table2, rcolumn);

                  if(lindex < 0) {
                     LOG.warn("Join column not found in left-hand table: " + lcolumn);
                     skippedColumns.add(ltable + "." + lcolumn);
                     continue;
                  }

                  if(rindex < 0) {
                     LOG.warn("Join column not found in right-hand table: " + rcolumn);
                     skippedColumns.add(rtable + "." + rcolumn);
                     continue;
                  }

                  lindex += colOffset; // index in joined table

                  lcolumns.add(lindex);
                  rcolumns.add(rindex);
                  joins.add(type);

                  if(!op.isKey()) {
                     eqJoin = false;
                  }
                  else {
                     eqOp = eqOp | type;
                  }
               }
            }

            if(shouldProcess && crossJoin) {
               table = PostProcessor.crossJoin(table, table2);
               continue join1;
            }

            TableLens ntable;

            // inner join?
            if(eqJoin) {
               if(lcolumns.isEmpty()) {
                  warnNoJoinColumns(i, rtable, lenses, table2, shouldProcess,
                                    skippedColumns);
               }

               int[] larr = new int[lcolumns.size()];
               int[] rarr = new int[rcolumns.size()];

               for(int j = 0; j < larr.length; j++) {
                  larr[j] = lcolumns.get(j);
               }

               for(int j = 0; j < rarr.length; j++) {
                  rarr[j] = rcolumns.get(j);
               }

               ntable = PostProcessor.join(table, table2, larr, rarr, eqOp);
            }
            // cross join?
            else {
               ntable = PostProcessor.crossJoin(table, table2);
            }

            // non-equal joins
            if(!eqJoin) {
               SelfJoinTableLens stable = new SelfJoinTableLens(ntable);

               for(int j = 0; j < joins.size(); j++) {
                  int lindex = lcolumns.get(j);
                  int rindex = rcolumns.get(j);
                  int type = joins.get(j);

                  rindex += table.getColCount();
                  stable.addJoin(lindex, type, rindex);
               }

               ntable = stable;
            }

            table = ntable;
         }

         for(int i = 0; i < table.getColCount(); i++) {
            table.setColumnIdentifier(i, ids.get(i));
         }

         return table;
      }
      catch(CrossJoinCellCountBeyondLimitException ex) {
         if(getTable() != null) {
            ex.setTableName(getTable().getName());
         }

         throw ex;
      }
      finally {
         // @by stephenwebster, Reclaim resources to prevent thread leak.
         if(executor != null && !executor.isShutdown()) {
            executor.shutdown();
         }
      }
   }

   /**
    * Builds the {@link MessageException} to throw for a failed sub-query future.
    *
    * @param ex         the {@link ExecutionException} thrown by {@code Future.get()}.
    * @param cleanCause the sub-query's clean root-cause text drained from
    *                    {@link XNodeMetaTable#LAST_FAILED_QUERY_MESSAGE} on that sub-query's
    *                    own (possibly pooled) thread, or {@code null} if none was captured.
    * @return the exception to throw.
    */
   private MessageException toMessageException(ExecutionException ex, String cleanCause) {
      MessageException mex;

      // need to log in case this is run from scheduler
      if(ex.getCause() instanceof MessageException) {
         mex = (MessageException) ex.getCause();

         // @by Bug #78972: the sub-query's own MessageException message may still carry
         // the raw, unwrapped exception text (e.g. "java.sql.SQLSyntaxErrorException: ...")
         // because it was built from Tool.addUserWarning's own un-cleaned text
         // (XSessionManager.getXNodeTableLens), not from the clean root-cause text that
         // same method also captures into XNodeMetaTable.LAST_FAILED_QUERY_MESSAGE. Prefer
         // the clean text when one was drained.
         if(cleanCause != null && !cleanCause.isBlank()) {
            mex = new MessageException(cleanCause, mex.getLogLevel(), mex.isDumpStack(),
                                        mex.getWarningLevel());
         }

         LOG.warn("Subquery execution error: " + mex.getMessage());
      }
      else {
         String msg = cleanCause != null && !cleanCause.isBlank() ?
            cleanCause : ex.getCause().getMessage();
         mex = new MessageException(msg);
         LOG.warn("Subquery execution error: " + ex.getCause(), ex);
      }

      return mex;
   }

   /**
    * Get the string representation of an attribute column.
    * @param column the specified attribute column.
    * @return the string representation of the attribute column.
    */
   @Override
   protected String getAttributeColumn(AttributeRef column) {
      if(column == null) {
         return null;
      }

      String col = getAttributeString(column);
      colset.add(col);

      return col;
   }

   /**
    * Get the alias of a column.
    * @param column the specified column.
    * @return the alias of the column, <tt>null</tt> if not exists.
    */
   @Override
   protected String getAlias(ColumnRef column) {
      String alias = column.getAlias();

      if(alias != null) {
         return requiresUpperCasedAlias(alias) ? alias.toUpperCase() : alias;
      }

      DataRef attr = getBaseAttribute(column);

      if(attr.isExpression()) {
         String name = attr.getName();
         return requiresUpperCasedAlias(name) ? name.toUpperCase() : name;
      }

      return null;
   }

   /**
    * Get the target jdbc query to merge into.
    * @return the target jdbc query to merge into.
    */
   @Override
   public JDBCQuery getQuery0() throws Exception {
      if(!isSourceMergeable()) {
         return null;
      }

      if(nquery == null) {
         JDBCQuery query0 = queries[0].getQuery();
         nquery = (JDBCQuery) query0.clone();
         nquery.setSQLDefinition(new UniformSQL());
         int maxRows = Integer.parseInt(SreeEnv.getProperty("join.table.maxrows", "0"));
         nquery.setMaxRows(maxRows);
         // read by JDBCHandler so XNodeTableLens can warn when the merged join is truncated
         nquery.setProperty("join.table.maxrows", maxRows);
         nquery.setName(box.getWSName() + "." + getTableDescription(table.getName()));
      }

      return nquery;
   }

   /**
    * Get the target sql to merge into.
    * @return the target sql to merge into.
    */
   @Override
   protected UniformSQL getUniformSQL() {
      try {
         getQuery();
      }
      catch(Exception ex) {
         LOG.warn("Failed to get the query for the uniform SQL", ex);
      }

      return nquery == null ? null : (UniformSQL) nquery.getSQLDefinition();
   }

   /**
    * Merge the query.
    */
   @Override
   public void merge(VariableTable vars) throws Exception {
      if(!isSourceMergeable() || !isMergePreferred()) {
         ColumnSelection columns = getTable().getColumnSelection();

         for(int i = 0; i < columns.getAttributeCount(); i++) {
            ColumnRef column = (ColumnRef) columns.getAttribute(i);
            column.setProcessed(false);
         }

         this.ginfo = (AggregateInfo) getAggregateInfo().clone();
         mergeOrderBy();
         return;
      }

      boolean ptable = true;

      for(AssetQuery query : queries) {
         if(!(query instanceof PhysicalBoundQuery)) {
            ptable = false;
            break;
         }

         PhysicalBoundQuery pquery = (PhysicalBoundQuery) query;

         if(!((PhysicalBoundQuery) query).isPhysicalTable() || pquery.getMaxRows(false) > 0) {
            ptable = false;
            break;
         }
      }

      // all the sub queries may be treated as physical tables?
      // do not enable vpm in sub queries but in new query
      for(AssetQuery query : queries) {
         if(ptable) {
            ((PhysicalBoundQuery) query).setVPMEnabled(false);
         }

         query.merge(vars);
      }

      super.merge(vars);

      if(!ptable) {
         return;
      }

      // all the sub queries may be treated as physical tables?
      // replace sub queries with physical tables
      UniformSQL nsql = getUniformSQL();

      for(int i = 0; i < nsql.getTableCount(); i++) {
         SelectTable stable = nsql.getSelectTable(i);

         if(!(stable.getName() instanceof UniformSQL)) {
            continue;
         }

         UniformSQL sub = (UniformSQL) stable.getName();
         SelectTable subTable = sub.getSelectTable(0);

         stable.setSchema(subTable.getSchema());
         stable.setCatalog(subTable.getCatalog());
         stable.setName(subTable.getName());
         stable.setQuotedSegments(subTable.getQuotedSegments());
      }

      nquery.setVPMEnabled(box.isVPMEnabled());
      nquery = (JDBCQuery) VpmProcessor.getInstance().applyConditions(nquery, vars, false, box.getUser());
      nquery = (JDBCQuery) VpmProcessor.getInstance().applyHiddenColumns(nquery, vars, box.getUser());
      nquery.setVPMEnabled(false);
   }

   /**
    * Merge from clause.
    * @return <tt>true</tt> if fully merged, <tt>false</tt> otherwise.
    */
   @Override
   protected boolean mergeFrom(VariableTable vars) {
      UniformSQL nsql = getUniformSQL();
      List<XJoin> ojoins = new ArrayList<>();

      for(int i = 0; i < queries.length; i++) {
         UniformSQL sql = queries[i].getUniformSQL();
         sql.setSubQuery(true);
         // @by anton, clearing the order-by clause on subqueries can break the semantics of the query if the subquery
         // has a row limit.
//         sql.removeAllOrderByFields();
         sql.setCacheable(true);
         nsql.addTable(tables[i].getName(), sql);

         for(int ri = i + 1; ri < queries.length; ri++) {
            String ltable = tables[i].getName();
            String rtable = tables[ri].getName();
            TableAssemblyOperator top = table.getOperator(ltable, rtable);

            if(top == null) {
               continue;
            }

            int koperation = top.getKeyOperation();

            if(koperation == TableAssemblyOperator.CROSS_JOIN ||
               box.isIgnoreFiltering())
            {
               continue;
            }

            for(int j = 0; j < top.getOperatorCount(); j++) {
               TableAssemblyOperator.Operator op = top.getOperator(j);
               int operation = op.getOperation();

               ColumnRef lcolumn = (ColumnRef) op.getLeftAttribute();
               ColumnRef rcolumn = (ColumnRef) op.getRightAttribute();
               lcolumn = AssetUtil.findColumn(
                  tables[i].getColumnSelection(true), lcolumn);
               rcolumn = AssetUtil.findColumn(
                  tables[ri].getColumnSelection(true), rcolumn);

               if(lcolumn == null || rcolumn == null) {
                  continue;
               }

               DataRef lattr = AssetUtil.getOuterAttribute(ltable, lcolumn);
               DataRef rattr = AssetUtil.getOuterAttribute(rtable, rcolumn);
               ColumnRef lcolumn2 = new ColumnRef(lattr);
               lcolumn2 = findColumn(lcolumn2);
               ColumnRef rcolumn2 = new ColumnRef(rattr);
               rcolumn2 = findColumn(rcolumn2);
               String lcol = getColumn(lcolumn2);
               String rcol = getColumn(rcolumn2);
               // @by billh, delegate the quote function to sql helper
               // lcol = quoteColumn(lcol);
               // rcol = quoteColumn(rcol);

               XExpression lexp = new XExpression(lcol, XExpression.EXPRESSION);
               XExpression rexp = new XExpression(rcol, XExpression.EXPRESSION);
               String symbol;

               switch(operation) {
               case TableAssemblyOperator.INNER_JOIN:
                  symbol = "=";
                  break;
               case TableAssemblyOperator.LEFT_JOIN:
                  symbol = "*=";
                  break;
               case TableAssemblyOperator.RIGHT_JOIN:
                  symbol = "=*";
                  break;
               case TableAssemblyOperator.FULL_JOIN:
                  symbol = "*=*";
                  break;
               case TableAssemblyOperator.NOT_EQUAL_JOIN:
                  symbol = "<>";
                  break;
               case TableAssemblyOperator.GREATER_JOIN:
                  symbol = ">";
                  break;
               case TableAssemblyOperator.GREATER_EQUAL_JOIN:
                  symbol = ">=";
                  break;
               case TableAssemblyOperator.LESS_JOIN:
                  symbol = "<";
                  break;
               case TableAssemblyOperator.LESS_EQUAL_JOIN:
                  symbol = "<=";
                  break;
               default:
                  throw new RuntimeException(
                     "Unsupported operation found: " + operation);
               }

               XJoin join = new XJoin(lexp, rexp, symbol);
               join.setTable1(ltable);
               join.setTable2(rtable);
               ojoins.add(join);
               nsql.addJoin(join);
            }
         }
      }

      if(ojoins.size() > 0) {
         nsql.setOriginalJoins(ojoins);
      }

      return true;
   }

   /**
    * If the merged columns are in a subquery, return the name
    * of the subquery (e.g. select col1 from (select ...) sub1).
    */
   @Override
   protected String getMergedTableName(ColumnRef column) {
      return column.getEntity();
   }

   /**
    * Check if is an qualified name.
    * @param name the specified name.
    * @return <tt>true</tt> if yes, <tt>false</tt> otherwise.
    */
   @Override
   protected boolean isQualifiedName(String name) {
      if(super.isQualifiedName(name)) {
         return true;
      }

      return colset.contains(name);
   }

   /**
    * Get the default column selection.
    * @return the default column selection.
    */
   @Override
   protected ColumnSelection getDefaultColumnSelection0() {
      TableAssembly[] tables = getTableAssemblies();

      if(tables == null || tables.length == 0) {
         return null;
      }

      ColumnSelection columns = new ColumnSelection();

      for(int i = 0; i < tables.length; i++) {
         TableAssembly table = tables[i];
         String tname = table.getName();
         queries[i].validateColumnSelection();
         ColumnSelection tcolumns = table.getColumnSelection(true);

         for(int j = 0; j < tcolumns.getAttributeCount(); j++) {
            ColumnRef tcolumn = (ColumnRef) tcolumns.getAttribute(j);
            DataRef attr = AssetUtil.getOuterAttribute(tname, tcolumn);
            String dtype = tcolumn.getDataType();
            ColumnRef column = new ColumnRef(attr);
            column.setDataType(dtype);
            columns.addAttribute(column);
         }

         AssetUtil.fixAlias(columns);
      }

      return columns;
   }

   /**
    * Set the query level.
    * @param level the specified query level.
    */
   @Override
   public void setLevel(int level) {
      super.setLevel(level);

      for(AssetQuery query : queries) {
         query.setLevel(level + 1);
      }
   }

   /**
    * Get a text description of how the query will be executed.
    * @return the text description.
    */
   @Override
   public QueryNode getQueryPlan() throws Exception {
      QueryNode plan = super.getQueryPlan();
      StringBuilder buffer = new StringBuilder();
      StringBuilder sb = new StringBuilder();
      String desc = catalog.getString("common.joinMerge");
      String parameters = getVariablesString(null);
      buffer.append(parameters);
      buffer.append(desc);
      QueryNode qnode = (plan != null) ? plan : getQueryNode(buffer.toString());

      if(plan == null) {
         qnode.setParameters(parameters);
         qnode.setNotes(List.of(desc));
      }

      for(int i = 0; i < queries.length; i++) {
         QueryNode node = queries[i].getQueryPlan();
         qnode.addNode(node);
         String rightTable = queries[i].getTable().getName();

         if(i > 0) {
            boolean joined = false;
            sb.append(' ');
            TableAssemblyOperator crossJoinOperator = null;

            for(int j = 0; j < i; j++) {
               String leftTable = queries[j].getTable().getName();
               TableAssemblyOperator op = table.getOperator(leftTable, rightTable);

               if(op != null) {
                  // Give priority to non-cross-join operators
                  if(!op.isCrossJoin()) {
                     sb.append(op.getOperatorString()).append(' ');
                     joined = true;
                     break;
                  }
                  else {
                     crossJoinOperator = op;
                  }
               }
            }

            if(!joined) {
               TableAssemblyOperator op = crossJoinOperator != null ?
                  crossJoinOperator : table.getOperator(rightTable);

               if(op != null) {
                  sb.append(op.getOperatorString()).append(' ');
               }
            }
         }

         sb.append(rightTable);
      }

      qnode.setRelation(sb.toString());
      return qnode;
   }

   /**
    * Set the plan flag.
    * @param plan <tt>true</tt> if for plan only, <tt>false</tt> otherwise.
    */
   @Override
   public void setPlan(boolean plan) {
      super.setPlan(plan);

      for(AssetQuery query : queries) {
         query.setPlan(plan);
      }
   }

   /**
    * Get the number of child queries.
    */
   @Override
   public int getChildCount() {
      return queries.length;
   }

   /**
    * Get the specified child query.
    */
   @Override
   public AssetQuery getChild(int idx) {
      return queries[idx];
   }

   /**
    * Get the catalog.
    * @return the catalog part in sql statement if any.
    */
   @Override
   public String getCatalog() {
      for(AssetQuery query : queries) {
         String catalog = query.getCatalog();

         if(catalog != null && catalog.length() > 0) {
            return catalog;
         }
      }

      return null;
   }

   /**
    * Get query icon.
    */
   @Override
   protected String getIconPath() {
      return "/inetsoft/report/gui/composition/images/join.png";
   }

   /**
    * Check if the column should be added to the merged selection.
    */
   @Override
   protected boolean isColumnExists(DataRef column) {
      String table = column.getEntity();

      for(int i = 0; i < tables.length && i < queries.length; i++) {
         if(tables[i].getName().equals(table)) {
            XSelection sel = queries[i].getUniformSQL().getSelection();
            return isColumnOnSelection(column, sel);
         }
      }

      return false;
   }

   private static final class GroupedThreadFactory implements ThreadFactory {
      @Override
      public Thread newThread(Runnable r) {
         GroupedThread thread = new GroupedThread(r);
         thread.setPrincipal(ThreadContext.getContextPrincipal());
         thread.setDaemon(true);
         return thread;
      }
   }

   @Override
   protected Object getQueryProperty(String name) {
      Object val = super.getQueryProperty(name);

      if(val == null) {
         for(AssetQuery query : queries) {
            val = query.getQueryProperty(name);

            if(val != null) {
               break;
            }
         }
      }

      return val;
   }

   private AbstractJoinTableAssembly table; // join table assembly
   private TableAssembly[] tables; // base tables
   private AssetQuery[] queries; // base queries
   private JDBCQuery nquery; // new query
   private final Set<String> colset; // columns
   private transient Boolean sourceMergeable;

   /**
    * An equal join is about to be built with no usable join column, which makes the join
    * table empty. Log which route led here and tell the user why the table is empty.
    *
    * @param index         index of the table being joined to the tables before it.
    * @param rtable        name of that table.
    * @param lenses        the lenses of the tables joined so far.
    * @param table2        the lens of the table being joined.
    * @param hasOperator   true if some earlier table has an operator to it.
    * @param skipped       the "table.column" refs that were not found in the lenses.
    */
   private void warnNoJoinColumns(int index, String rtable, TableLens[] lenses,
                                  TableLens table2, boolean hasOperator,
                                  List<String> skipped)
   {
      String route;
      String key;
      String arg;

      if(!skipped.isEmpty()) {
         route = "skipped (join column not found at the skip site)";
         key = "common.join.columnNotFound";
         arg = skipped.get(0);
      }
      else if(hasOperator) {
         route = "list empty (operator present but it holds no join condition)";
         key = "common.join.noCondition";
         arg = rtable;
      }
      else {
         route = "no operator (no join operator from any earlier table to table " +
            index + ")";
         key = "common.join.noCondition";
         arg = rtable;
      }

      StringBuilder ops = new StringBuilder();

      for(int k = 0; k < index; k++) {
         TableAssemblyOperator top = this.table.getOperator(tables[k].getName(), rtable);

         if(top == null) {
            continue;
         }

         for(TableAssemblyOperator.Operator op : top.getOperators()) {
            ops.append(" [").append(tables[k].getName()).append("->").append(rtable)
               .append(" lindex=").append(AssetUtil.findColumn(lenses[k], op.getLeftAttribute()))
               .append(" rindex=").append(AssetUtil.findColumn(table2, op.getRightAttribute()))
               .append(']');
         }
      }

      LOG.error("Join {} has no usable join columns, the result is empty. route={}, " +
                "table index={}, tables={}, operators={}", table.getName(), route, index,
                Arrays.stream(tables).map(TableAssembly::getName).toList(),
                ops.length() == 0 ? " none" : ops);
      String msg = Catalog.getCatalog().getString(key, table.getName(), arg);
      Tool.addUserMessage(new UserMessage(msg, ConfirmException.ERROR));
   }

   private static final Logger LOG = LoggerFactory.getLogger(JoinQuery.class);
}
