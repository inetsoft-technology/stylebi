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

import inetsoft.mv.MVTool;
import inetsoft.mv.MVTransformer;
import inetsoft.report.composition.QueryTreeModel.QueryNode;
import inetsoft.report.filter.SumFormula;
import inetsoft.report.internal.Util;
import inetsoft.report.internal.table.TableFormat;
import inetsoft.report.lens.MaxRowsTableLens;
import inetsoft.sree.SreeEnv;
import inetsoft.uql.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.*;
import inetsoft.uql.asset.internal.ScriptIterator.ScriptListener;
import inetsoft.uql.erm.*;
import inetsoft.uql.erm.vpm.VpmProcessor;
import inetsoft.uql.jdbc.*;
import inetsoft.uql.jdbc.util.ConditionListHandler;
import inetsoft.uql.jdbc.util.JDBCUtil;
import inetsoft.uql.jdbc.util.SQLTypes;
import inetsoft.uql.jdbc.util.VarSQL;
import inetsoft.uql.path.XSelection;
import inetsoft.uql.schema.*;
import inetsoft.uql.util.*;
import inetsoft.uql.viewsheet.CalculateRef;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.internal.VSUtil;
import inetsoft.util.*;
import inetsoft.util.script.FormulaContext;
import inetsoft.util.script.ScriptEnv;
import inetsoft.util.script.ScriptException;
import inetsoft.util.script.ScriptStateLint;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import inetsoft.util.script.graal.ScriptScope;
import inetsoft.util.script.graal.ScriptTimeoutGuard;
import inetsoft.util.swap.DataUnavailable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.Serializable;
import java.security.Principal;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Preprocess Asset query executes a table assembly.
 * @version 8.0
 * @author InetSoft Technology Corp
 */
public abstract class PreAssetQuery implements Serializable, Cloneable {
   /**
    * Fix the sub query mode.
    */
   public static int fixSubQueryMode(int mode) {
      if(AssetQuerySandbox.isLiveMode(mode)) {
         return mode | AssetQuerySandbox.EMBEDDED_MODE;
      }

      return mode;
   }

   public static boolean fixSubQueryMetadataState(AbstractTableAssembly table, boolean metadata) {
      AggregateInfo aggInfo = table.getAggregateInfo();

      if(metadata && aggInfo != null && aggInfo.isCrosstab()) {
         metadata = false;
      }

      return metadata;
   }

   /**
    * Create an asset query.
    */
   public PreAssetQuery(int mode, AssetQuerySandbox box, boolean stable) {
      super();

      this.mode = mode;
      this.box = box;

      this.mergeable = false;
      this.merged = false;
      this.squeryop = -1;
      this.stable = stable;
      this.used = new ColumnSelection();
      this.sinfo = new SortInfo();
      this.ginfo = new AggregateInfo();
      this.gcolumns = new ColumnSelection();
      this.gmerged = false;
      this.preconds = null;
      this.catalog = Catalog.getCatalog(box.getUser());
      this.format = new AttributeFormat2();
   }

   /**
    * Get the table assembly to be executed.
    * @return the table assembly.
    */
   protected abstract TableAssembly getTable();

   /**
    * Check if the source is mergeable.
    * @return <tt>true</tt> if mergeable, <tt>false</tt> otherwise.
    */
   protected abstract boolean isSourceMergeable() throws Exception;

   /**
    * Get the default column selection internally.
    * @return the default column selection.
    */
   protected abstract ColumnSelection getDefaultColumnSelection0();

   /**
    * Get the string representation of an attribute column.
    * @param column the specified attribute column.
    * @return the string representation of the attribute column.
    */
   protected abstract String getAttributeColumn(AttributeRef column);

   /**
    * Get the alias of a column.
    * @param attr the specified column.
    * @return the alias of the column, <tt>null</tt> if not exists.
    */
   protected abstract String getAlias(ColumnRef attr);

   /**
    * Get the target jdbc query to merge into.
    * @return the target jdbc query to merge into.
    */
   public abstract JDBCQuery getQuery() throws Exception;

   /**
    * Get the target jdbc query to merge into.
    * @return the target jdbc query to merge into.
    */
   public JDBCQuery getQuery0() throws Exception {
      return null;
   }

   /**
    * Get the target sql to merge into.
    * @return the target sql to merge into.
    */
   protected abstract UniformSQL getUniformSQL();

   /**
    * Merge from clause.
    * @return <tt>true</tt> if fully merged, <tt>false</tt> otherwise.
    */
   protected abstract boolean mergeFrom(VariableTable vars) throws Exception;

   /**
    * If the merged columns are in a subquery, return the name of the subquery
    * (e.g. select col1 from (select ...) sub1).
    */
   protected abstract String getMergedTableName(ColumnRef column);

   /**
    * Get the catalog.
    * @return the catalog part in sql statement if any.
    */
   public abstract String getCatalog();

   /**
    * Check if the asset query is composite.
    */
   public boolean isComposite() {
      return false;
   }

   /**
    * Check if treated as a sub query.
    * @return <tt>true</tt> if treated as a sub query, <tt>false</tt>
    * otherwise.
    */
   protected boolean isSubQuery() {
      return squery;
   }

   /**
    * Set the sub query flag.
    * @param sub <tt>true</tt> if treated as a sub query, <tt>false</tt>
    * otherwise.
    */
   protected void setSubQuery(boolean sub) {
      this.squery = sub;
   }


   /**
    * Check if treated as a join sub query.
    * @return <tt>true</tt> if treated as a join sub query, <tt>false</tt>
    * otherwise.
    */
   public boolean isJoinSubTable() {
      return joinSubTable;
   }

   /**
    * Set the sub join sub query flag.
    * @param joinSubTable <tt>true</tt> if treated as a join sub query, <tt>false</tt>
    * otherwise.
    */
   public void setJoinSubTable(boolean joinSubTable) {
      this.joinSubTable = joinSubTable;
   }

   /**
    * Check if treated as a sub query in where.
    * @return <tt>true</tt> if treated as a sub query in where, <tt>false</tt>
    * otherwise.
    */
   protected boolean isWhereSubQuery() {
      return wquery;
   }

   /**
    * Set the sub query in where flag.
    * @param wsub <tt>true</tt> if treated as a sub query in where,
    * <tt>false</tt> otherwise.
    */
   protected void setWhereSubQuery(boolean wsub) {
      this.wquery = wsub;
   }

   /**
    * Check if treated as a sub table.
    * @return <tt>true</tt> if treated as a sub table, <tt>false</tt>
    * otherwise.
    */
   public boolean isSubTable() {
      return stable;
   }

   /**
    * Get the query level.
    * @return the query level.
    */
   public int getLevel() {
      return level;
   }

   /**
    * Set the query level.
    * @param level the specified query level.
    */
   public void setLevel(int level) {
      this.level = level;
   }

   /**
    * Get the option of subquery.
    */
   protected int getSubQueryOption() {
      return squeryop;
   }

   /**
    * Set the option of subquery.
    */
   protected void setSubQueryOption(int op) {
      squeryop = op;
   }

   /**
    * Get the plan prefix.
    */
   protected String getPlanPrefix() {
      StringBuilder sb = new StringBuilder();

      if(level != 0) {
         sb.append("[");
         sb.append(level);
         sb.append("]");
      }

      for(int i = 0; i < level; i++) {
         sb.append("...");
      }

      return sb.toString();
   }

   /**
    * Check if requires uppercased alias.
    * @param alias the specified alias.
    * @return <tt>true</tt> if requires uppercased alias.
    */
   protected boolean requiresUpperCasedAlias(String alias) {
      // @by billh, a work around for oracle, an aliased column in a sub query
      // has to be uppercase for the select clause of the main query to locate.

      // not sub query? do not apply uppercase
      if(!isSubQuery()) {
         return false;
      }

      SQLHelper helper = getSQLHelper(getUniformSQL());
      return helper.requiresUpperCasedAlias(alias);
   }

   protected SQLHelper getSQLHelper(UniformSQL sql) {
      if(sqlHelperCache == null) {
         sqlHelperCache = new IdentityHashMap<>(4);
      }

      return sqlHelperCache.computeIfAbsent(sql, s -> SQLHelper.getSQLHelper(s, box.getUser()));
   }

   /**
    * Return the quote for quoted alias for some db.
    */
   protected String getColumnAliasQuote() {
      SQLHelper helper = getSQLHelper(getUniformSQL());
      helper = helper == null ? new SQLHelper() : helper;
      return helper.getQuote();
   }

   /**
    * Get the default column selection.
    * @return the default column selection.
    */
   public final ColumnSelection getDefaultColumnSelection() {
      ColumnSelection columns = box.getDefaultColumnSelection(getTable().getName());

      if(columns == null) {
         columns = getDefaultColumnSelection0();
         box.setDefaultColumnSelection(getTable().getName(), columns);
      }

      return columns;
   }

   /**
    * Separate a condition list into the groups between its top level junctions. If every
    * junction is AND each item is its own group.
    *
    * @param conds the condition list.
    *
    * @return the index ranges (from, to) of the items of each group, <tt>null</tt> if the
    * list cannot be separated because a junction of its top level is OR.
    */
   static List<int[]> getTopLevelGroups(ConditionList conds) {
      boolean allAnd = true;
      int minLevel = Integer.MAX_VALUE;

      for(int i = 1; i < conds.getSize(); i += 2) {
         minLevel = Math.min(minLevel, conds.getItem(i).getLevel());

         if(conds.getJunction(i) == JunctionOperator.OR) {
            allAnd = false;
         }
      }

      for(int i = 1; i < conds.getSize(); i += 2) {
         if(conds.getItem(i).getLevel() == minLevel &&
            conds.getJunction(i) == JunctionOperator.OR)
         {
            return null;
         }
      }

      List<int[]> groups = new ArrayList<>();
      int groupStart = 0;

      // a group is the items between two top level junctions
      for(int i = 1; i <= conds.getSize(); i += 2) {
         if(i == conds.getSize() ||
            allAnd || conds.getItem(i).getLevel() == minLevel)
         {
            groups.add(new int[] { groupStart, i - 1 });
            groupStart = i + 1;
         }
      }

      return groups;
   }

   /**
    * Reject a condition, which is not merged into the sql, on a column that the sql doesn't
    * select because a vpm hides it.
    */
   private void checkHiddenConditionColumn(ColumnRef column, VariableTable vars)
      throws Exception
   {
      if(this instanceof AssetQuery query && column != null && !column.isExpression() &&
         !isColumnExists(column) && query.isVpmHidingColumns(vars))
      {
         throw new HiddenColumnConditionException(column);
      }
   }

   /**
    * Merge where clause.
    * @return <tt>true</tt> if fully merged, <tt>false</tt> otherwise.
    */
   protected boolean mergeWhere(VariableTable vars) throws Exception {
      ColumnSelection columns = getTable().getColumnSelection();
      ConditionList conds = getPreConditionList();
      ConditionList oldConds = conds.clone();
      ConditionList newConds = new ConditionList();

      boolean mergeSuccess = true;

      // The list can be separated if the junctions of its top level are all AND. An OR
      // nested inside a group (e.g. the range of a composite slider) does not matter, the
      // group is kept or removed as a whole. Bug #83806.
      List<int[]> groups = getTopLevelGroups(conds);
      boolean onlyAndJunction = groups != null;

      // Only separates the condition list if it has no top level OR junctions
      if(onlyAndJunction) {
         SQLHelper sqlHelper = getSQLHelper(getUniformSQL());

         // from the last group so the indexes of the other groups stay valid
         List<List<HierarchyItem>> removed = new ArrayList<>();

         for(int g = groups.size() - 1; g >= 0; g--) {
            int from = groups.get(g)[0];
            int to = groups.get(g)[1];
            boolean mergeable = true;

            for(int i = from; i <= to; i += 2) {
               if(!isConditionItemMergeable(conds.getConditionItem(i), sqlHelper)) {
                  mergeable = false;
                  break;
               }
            }

            if(mergeable) {
               continue;
            }

            List<HierarchyItem> items = new ArrayList<>();

            for(int i = from; i <= to; i++) {
               items.add(conds.getItem(i));
            }

            removed.add(0, items);

            // remove the group and the top level junction next to it
            int rmFrom = from;
            int rmTo = to;

            if(to + 1 < conds.getSize()) {
               rmTo = to + 1;
            }
            else if(from > 0) {
               rmFrom = from - 1;
            }

            for(int i = rmTo; i >= rmFrom; i--) {
               conds.remove(i);
            }
         }

         for(List<HierarchyItem> items : removed) {
            if(newConds.getSize() != 0) {
               newConds.append(new JunctionOperator());
            }

            if(items.size() == 1) {
               ((ConditionItem) items.get(0)).setLevel(0);
            }

            for(HierarchyItem item : items) {
               newConds.append(item);
            }
         }

         conds.trim();
      }

      // make sure the levels are correct after preview remove()
      conds.validate(columns);

      if(isPreConditionListMergeable() && isConditionMergeable(conds)) {
         UniformSQL nsql = getUniformSQL();
         ConditionListHandler handler = new PreConditionListHandler();
         XUtil.convertDateCondition(conds, vars);
         conds = ConditionUtil.splitOneOfCondition(conds, getSQLHelper(nsql));
         XFilterNode fnode = createXFilterNode(handler, conds, nsql, vars);
         XFilterNode oroot = nsql.getWhere();

         if(oroot == null) {
            nsql.setWhere(fnode);
         }
         else {
            XSet nroot = new XSet(XSet.AND);
            nroot.addChild(oroot);
            nroot.addChild(fnode);
            nsql.setWhere(nroot);
         }

         if(onlyAndJunction) {
            preconds = newConds;
         }
         else {
            conds.removeAllItems();
            return true;
         }
      }
      else {
         newConds = oldConds;
         preconds = oldConds;
         mergeSuccess = false;
      }

      // a condition on a column hidden by vpm can't be applied later either, a parent query
      // may merge this query's sql, which doesn't contain the condition
      for(int i = 0; i < newConds.getSize(); i += 2) {
         checkHiddenConditionColumn(
            findColumn(newConds.getConditionItem(i).getAttribute()), vars);
      }

      // add required columns for post process
      // condition column hide by vpm, do not merge it
      for(int i = 0; i < newConds.getSize(); i += 2) {
         ConditionItem item = newConds.getConditionItem(i);
         ColumnRef column = findColumn(item.getAttribute());
         addUsedColumn(column, columns);
         XCondition xcond = item.getXCondition();

         if(xcond instanceof AssetCondition) {
            AssetCondition acond = (AssetCondition) xcond;
            SubQueryValue sub = acond.getSubQueryValue();

            if(sub != null && sub.isCorrelated()) {
               DataRef mref = sub.getMainAttribute();
               column = findColumn(mref);
               addUsedColumn(column, columns);
            }
         }
      }

      return mergeSuccess;
   }

   /**
    * Check if the condition is a "one of" that the data source can not execute (Mongo).
    * Shared by the per-item and the whole-list mergeable checks so they stay in step.
    */
   private static boolean isOneOfUnsupported(XCondition xcond, SQLHelper sqlHelper) {
      return xcond != null && sqlHelper != null &&
         "mongo".equals(sqlHelper.getSQLHelperType()) &&
         xcond.getOperation() == XCondition.ONE_OF;
   }

   private boolean isConditionItemMergeable(ConditionItem item, SQLHelper sqlHelper)
      throws Exception
   {
      DataRef ref = item.getAttribute();
      ref = findColumn(ref);

      if(!isAttributeMergeable(ref)) {
         return false;
      }

      XCondition xcond = item.getXCondition();

      if(isOneOfUnsupported(xcond, sqlHelper)) {
         return false;
      }

      if((xcond instanceof DateCondition) && !(xcond instanceof DateRange)) {
         return true;
      }

      if(!(xcond instanceof Condition)) {
         return false;
      }

      Condition cond0 = (Condition) xcond;

      // Bug #82975, compared in memory with the order of the slider ticks, not by the db
      if(cond0.isMemoryOnly() && !ignoreMemoryOnly) {
         return false;
      }

      // check field value
      DataRef[] refs = cond0.getDataRefValues();

      for(int j = 0; j < refs.length; j++) {
         DataRef ref2 = refs[j];

         if(ref2 != null) {
            ref2 = findColumn(ref2);

            if(!isAttributeMergeable(ref2)) {
               return false;
            }
         }
      }

      // A JAVASCRIPT-typed condition value referencing field['Col'] needs a genuine per-row
      // `field` binding (see AssetConditionGroup's per-row field-expression evaluation), which
      // only the in-memory evaluation path provides -- force it non-mergeable so it is never
      // pushed into SQL as a single pre-resolved scalar (WBS-042).
      if(referencesFieldInJavascript(cond0)) {
         return false;
      }

      if(!(xcond instanceof AssetCondition)) {
         return true;
      }

      AssetCondition cond = (AssetCondition) xcond;

      // check sub query value
      SubQueryValue sub = cond.getSubQueryValue();

      if(sub == null) {
         return true;
      }

      TableAssembly table = sub.getTable();
      String source1 = table.getSource();
      String source2 = getTable().getSource();

      if(source1 == null || !source1.equals(source2)) {
         return false;
      }

      table = (TableAssembly) table.clone();
      AssetQuery query = AssetQuery.createAssetQuery(
         table, fixSubQueryMode(mode), box, true, -1L, false, true);
      query.setSubQuery(true);
      query.plan = PreAssetQuery.this.plan;

      if(!query.isQueryMergeable(true)) {
         return false;
      }

      UniformSQL sql = query.getUniformSQL();
      SQLHelper helper = getSQLHelper(sql);

      if(!helper.supportsOperation(SQLHelper.CONDITION_SUBQUERY)) {
         return false;
      }

      if(isQuantifiedSubQueryCondition(cond) &&
         !helper.supportsOperation(SQLHelper.CONDITION_SUBQUERY_ANY))
      {
         return false;
      }

      return true;
   }

   /**
    * Check if the condition compares with a sub query using '<' or '>', which is pushed down
    * as a quantified comparison (op ANY).
    */
   private static boolean isQuantifiedSubQueryCondition(AssetCondition cond) {
      int op = cond.getOperation();
      return cond.getSubQueryValue() != null &&
         (op == XCondition.LESS_THAN || op == XCondition.GREATER_THAN);
   }

   private boolean isConditionMergeable(ConditionList conds) {
      if(conds == null || conds.isEmpty()) {
         return true;
      }

      for(int i = 0; i < conds.getSize(); i += 2) {
         ConditionItem item = conds.getConditionItem(i);
         DataRef ref = item.getAttribute();

         if(ref instanceof AggregateRef) {
            ref = ((AggregateRef) ref).getDataRef();
         }
         else if(ref instanceof GroupRef) {
            ref = ((GroupRef) ref).getDataRef();
         }

         ColumnRef column = findColumn(ref);

         if(column != null && !column.isExpression() && !isColumnExists(column) ||
            !isMergeableDataType(column))
         {
            return false;
         }

         XCondition xcond = item.getXCondition();

         // see isConditionItemMergeable's identical check for the rationale (WBS-042)
         if(xcond instanceof Condition && referencesFieldInJavascript((Condition) xcond)) {
            return false;
         }
      }

      return true;
   }

   /**
    * True if any of the condition's values is a JAVASCRIPT-typed {@link ExpressionValue}
    * referencing the per-row {@code field} binding ({@code field['Col']}/{@code field.Col}).
    * Such a condition cannot be pushed into SQL as a single pre-resolved scalar -- see
    * {@link AssetConditionGroup}'s per-row field-expression re-evaluation (WBS-042).
    */
   private static boolean referencesFieldInJavascript(Condition cond) {
      for(Object val : cond.getValues()) {
         if(val instanceof ExpressionValue && ((ExpressionValue) val).referencesField()) {
            return true;
         }
      }

      return false;
   }

   /**
    * Merge group by clause.
    * @return <tt>true</tt> if fully merged, <tt>false</tt> otherwise.
    */
   /** Matches a SQL window-function call: the OVER keyword followed by '(' (case-insensitive). */
   private static final Pattern WINDOW_FN_PATTERN =
      Pattern.compile("\\bOVER\\s*\\(", Pattern.CASE_INSENSITIVE);

   /**
    * True if `column` is a window (analytic) function column. Detection is structural first: a
    * {@link WindowExpressionRef}-wrapped column (the first-class structured node built by
    * {@code /ws/table}'s {@code windowColumns}) is always a window column, no text inspection
    * needed. As a fallback — for a hand-authored {@code sql query table} column whose raw SQL
    * text contains an {@code OVER (...)} call but isn't a {@code WindowExpressionRef} — the
    * regex is still applied, preserving prior behavior. Such a column is neither a GROUP BY
    * dimension nor a standard aggregate; mergeGroupBy emits it into the SELECT list without
    * grouping/aggregating it. Package-private (static, no instance state) so it can be
    * unit-tested directly.
    */
   static boolean isWindowExpression(ColumnRef column) {
      if(column == null || !column.isExpression()) {
         return false;
      }

      DataRef ref = column.getDataRef();

      if(ref instanceof WindowExpressionRef) {
         return true;
      }

      if(!(ref instanceof ExpressionRef)) {
         return false;
      }

      String expr = ((ExpressionRef) ref).getExpression();
      return expr != null && WINDOW_FN_PATTERN.matcher(expr).find();
   }

   protected boolean mergeGroupBy() throws Exception {
      AggregateInfo info = getAggregateInfo();
      GroupRef[] groups = info.getGroups();
      AggregateRef[] aggregates = info.getAggregates();
      ColumnSelection columns = getTable().getColumnSelection();

      if(info.isEmpty()) {
         return true;
      }

      // add required columns for post process
      if(!isAggregateInfoMergeable()) {
         if(getPostAggregateInfo() != null) {
            info.clear();
            syncAggregateInfoByPostInfo(info);
         }
         else {
            for(int i = 0; i < groups.length; i++) {
               ColumnRef column = (ColumnRef) groups[i].getDataRef();
               column = findColumn(column);
               addUsedColumn(column, columns);
            }

            for(int i = 0; i < aggregates.length; i++) {
               ColumnRef column = (ColumnRef) aggregates[i].getDataRef();

               if(isAggregateExpression(column)) {
                  LOG.warn("Aggregate expression can't be merged in to SQL: " + column);
               }

               column = findColumn(column);
               addUsedColumn(column, columns);
            }
         }

         return false;
      }

      String product = getQuery() == null ? null :
         SQLHelper.getProductName(getQuery().getDataSource());
      boolean informix = "informix".equals(product);
      UniformSQL nsql = getUniformSQL();
      XSelection nselection = nsql.getSelection();

      for(int i = 0; i < columns.getAttributeCount();) {
         ColumnRef column = (ColumnRef) columns.getAttribute(i);
         GroupRef group = info.getGroup(column);

         // @by larryl, always add group column regardless of whether it's
         // visible since informix require group by to be on the select list.
         // VisibleTableLens will filter out the invisible column later.
         if((column.isVisible() || informix) && group != null) {
            mergeColumn(nselection, column);
            gcolumns.addAttribute(column);
         }

         AggregateRef[] aggs = info.getAggregates(column);

         if(column.isVisible() && aggs.length > 0) {
            mergeAggregates(nselection, aggs);
            gcolumns.addAttribute(column);
         }
         // A window expression column (e.g. RANK() OVER (ORDER BY SUM(x))) is neither a GROUP BY
         // dimension nor a standard aggregate. Emit it into the SELECT list as a plain expression
         // (via mergeColumn, NOT mergeAggregates — so it is not flagged as an aggregate) and leave
         // it OUT of the GROUP BY list (built below from info.getGroups() only). Without this it is
         // silently dropped from the SELECT when the table also carries group/aggregates.
         else if(column.isVisible() && group == null && isWindowExpression(column)) {
            // Use the 3-arg boolean mergeColumn (not the 2-arg void variant, which always
            // emits) so a window column that AssetQuery's override refuses to push down (a
            // non-pushable RANGE/GROUPS frame on a non-Postgres dialect) is kept OUT of
            // gcolumns when it's absent from the SELECT list — otherwise gcolumns count would
            // not match the emitted SQL columns on that hybrid grouped-SQL + in-memory-window
            // path. The 2-arg mergeColumn this replaces delegates with a hardcoded true, and
            // mergeGroupBy already returned false above when !isAggregateInfoMergeable(), so
            // passing true here is byte-identical to the prior unconditional
            // mergeColumn(nselection, column) + gcolumns.addAttribute(column) for every dialect
            // that CAN push the frame down (all-Postgres included).
            if(mergeColumn(nselection, column, true)) {
               gcolumns.addAttribute(column);
            }
         }

         // if we have no aggs or one agg for a column, increase the count by 1
         // if we have multiple aggregates for a column, must hop over added
         // cols
         i += Math.max(aggs.length, 1);
      }

      List list = new ArrayList();
      List<String> quotes = new ArrayList<>();
      boolean quoted = false;

      for(int i = 0; i < groups.length; i++) {
         GroupRef group = groups[i];
         ColumnRef column = (ColumnRef) group.getDataRef();
         column = findColumn(column);

         // column hide by vpm?
         if(column != null && !column.isExpression() &&
            !isColumnExists(column))
         {
            continue;
         }

         String col = getColumn(column);
         list.add(col);
         // keep the quoting of a column written as a quoted identifier, by position, another
         // group by field may have the same text (Bug #77786)
         int bidx = column == null || column.isExpression() ?
            -1 : getQuotedSourceIndex(column, col);

         if(bidx >= 0) {
            String seg = getQuotedSourceSegment(bidx);
            quotes.add(seg == null ? "" : seg);
            quoted = true;
         }
         else {
            // as setGroupBy(Object[]) quotes the field, by its text
            String seg = nsql.getQuotedFieldColumn(col);
            quotes.add(!nsql.isQuotedField(col) ? null : seg == null ? "" : seg);
         }
      }

      if(list.size() > 0) {
         String[] groupBy = (String[]) list.toArray(new String[list.size()]);

         if(quoted) {
            nsql.setGroupBy(groupBy, quotes.toArray(new String[0]));
         }
         else {
            nsql.setGroupBy(groupBy);
         }
      }

      // clear the original order by fields for they are useless
      nsql.removeAllOrderByFields();
      gmerged = true;

      // clear aggregate info to avoid post process
      info.clear();
      syncAggregateInfoByPostInfo(info);

      return true;
   }

   private void syncAggregateInfoByPostInfo(AggregateInfo info) {
      AggregateInfo postAggregateInfo = getPostAggregateInfo();

      if(postAggregateInfo != null) {
         info.setGroups(postAggregateInfo.getGroups());
         info.setAggregates(postAggregateInfo.getAggregates());
         info.setCrosstab(postAggregateInfo.isCrosstab());
         ginfo = (AggregateInfo) Tool.clone(info);
      }
   }

   /**
    * Merge having clause.
    * @return <tt>true</tt> if fully merged, <tt>false</tt> otherwise.
    */
   protected boolean mergeHaving(VariableTable vars) throws Exception {
      ColumnSelection columns = getTable().getColumnSelection();
      ConditionListWrapper wrapper = getPostConditionList();
      ConditionList conds = wrapper.getConditionList();
      // mergeGroupBy() (called before this method in merge()) clears the AggregateInfo
      // returned by getAggregateInfo() in place once it successfully merges a real GROUP
      // BY (gmerged == true), so getAggregateInfo() would look empty here even for a
      // genuinely aggregating level. Use the pre-merge snapshot in that case, matching
      // the existing gmerged ? ginfo : getAggregateInfo() idiom used elsewhere (see
      // getAggregate()).
      AggregateInfo aggregateInfo = gmerged ? ginfo : getAggregateInfo();

      // add required columns for post process
      // condition hide by vpm? do not merge it
      if(!isPostConditionListMergeable() || !isConditionMergeable(conds)) {
         // for crosstab or rotated table, we do not validate the condition list
         if(aggregateInfo.isCrosstab() || (getTable() instanceof RotatedTableAssembly))
         {
            return false;
         }

         for(int i = 0; i < conds.getSize(); i += 2) {
            ConditionItem item = conds.getConditionItem(i);
            DataRef ref = item.getAttribute();

            if(ref instanceof AggregateRef) {
               AggregateRef aggregate = (AggregateRef) item.getAttribute();
               ref = aggregate.getDataRef();
            }

            ColumnRef column = findColumn(ref);
            // a parent query may merge this query's sql, which doesn't contain the condition
            checkHiddenConditionColumn(column, vars);
            addUsedColumn(column, columns);
         }

         return false;
      }

      UniformSQL nsql = getUniformSQL();

      ConditionListHandler handler = new PostConditionListHandler();
      XUtil.convertDateCondition(conds, vars);
      XFilterNode fnode = createXFilterNode(handler, conds, nsql, vars);

      // If this query level doesn't aggregate on its own (e.g. a mirror/pass-through
      // over an already-aggregated subquery), the referenced columns are plain values
      // from this level's perspective, so the condition must be a WHERE. A HAVING with
      // no GROUP BY implicitly treats the whole result as one aggregate group, which
      // strict dialects (e.g. Derby) reject once the SELECT list has non-aggregate
      // columns.
      if(aggregateInfo.isEmpty()) {
         XFilterNode oroot = nsql.getWhere();

         if(oroot == null) {
            nsql.setWhere(fnode);
         }
         else {
            XSet nroot = new XSet(XSet.AND);
            nroot.addChild(oroot);
            nroot.addChild(fnode);
            nsql.setWhere(nroot);
         }
      }
      else {
         XFilterNode oroot = nsql.getHaving();

         if(oroot == null) {
            nsql.setHaving(fnode);
         }
         else {
            XSet nroot = new XSet(XSet.AND);
            nroot.addChild(oroot);
            nroot.addChild(fnode);
            nsql.setHaving(nroot);
         }
      }

      conds.removeAllItems();

      return true;
   }

   /**
    * Build condition tree from condition list.
    */
   protected XFilterNode createXFilterNode(ConditionListHandler handler,
                                           ConditionList conds,
                                           UniformSQL nsql, VariableTable vars)
   {
      return handler.createXFilterNode(conds, nsql, vars);
   }

   /**
    * Check if part of the user sort is left to the in-memory sort after the merge, because the
    * aggregate info cannot be merged into the SQL (Bug #83671). The table's own sort info
    * is cleared when only the group columns are merged into the ORDER BY, so it does not show
    * this part.
    */
   boolean hasInMemorySort() {
      return sinfo != null && !sinfo.isEmpty();
   }

   /**
    * Merge order by clause.
    * @return <tt>true</tt> if fully merged, <tt>false</tt> otherwise.
    */
   protected boolean mergeOrderBy() throws Exception {
      SortInfo sinfo = getTable() instanceof EmbeddedTableAssembly ?
         (SortInfo) getSortInfo().clone() : getSortInfo();;

      // group by not empty? only sort on group/aggregate columns is permitted
      if(!ginfo.isEmpty()) {
         SortRef[] sorts = sinfo.getSorts();

         for(int i = sorts.length - 1; i >= 0; i--) {
            AggregateRef aggregate = ginfo.getAggregate(sorts[i]);
            GroupRef group = ginfo.getGroup(sorts[i]);

            // normal column?
            if(aggregate == null && group == null) {
               sinfo.removeSort(i);
            }
            // aggregate column?
            else if(group == null && aggregate != null) {
               int order = sorts[i].getOrder();
               SortRef sort = new SortRef(aggregate);

               sinfo.removeSort(i);
               sort.setOrder(order);
               sinfo.addSort(i, sort);
            }
         }
      }

      ColumnSelection columns = getTable().getColumnSelection();
      boolean smergeable = true;

      // group info not mergeable? add group columns as sort columns in order
      if(!ginfo.isEmpty() && !isAggregateInfoMergeable()) {
         this.sinfo = (SortInfo) sinfo.clone();
         GroupRef[] groups = ginfo.getGroups();
         sinfo.clear();

         for(int i = 0; i < groups.length; i++) {
            ColumnRef column = (ColumnRef) groups[i].getDataRef();
            column = findColumn(column);
            SortRef sort = this.sinfo.getSort(column);

            if(sort == null) {
               sort = new SortRef(column);
               sort.setOrder(XConstants.SORT_ASC);
            }

            // group order not mergeable? post process the sort info
            if(!isGroupOrderMergeable(groups[i])) {
               smergeable = false;
            }

            if(!sinfo.containsSort(sort)) {
               sinfo.addSort(sort);
            }
         }
      }

      if(!isSourceMergeable() || !smergeable) {
         return false;
      }

      if(sinfo.isEmpty()) {
         return true;
      }

      SortRef[] sorts = sinfo.getSorts();

      if(!isSortInfoMergeable0(sinfo)) {
         for(int i = 0; i < sorts.length; i++) {
            DataRef ref = sorts[i].getDataRef();
            ColumnRef column = findColumn(ref);
            addUsedColumn(column, columns);
         }

         return false;
      }

      UniformSQL nsql = getUniformSQL();
      SQLHelper helper = getSQLHelper(nsql);
      boolean acorder = helper.supportsOperation(SQLHelper.AGGREGATE_COLUMN_ORDERBY);

      for(int i = sorts.length - 1; i >= 0; i--) {
         DataRef attr = sorts[i].getDataRef();
         String col;
         ColumnRef column = null;

         if(attr instanceof AggregateRef) {
            AggregateRef aggregate = (AggregateRef) attr;
            column = (ColumnRef) aggregate.getDataRef();
            col = !acorder ? getAlias(column) : getAggregateExpression(aggregate);
         }
         else {
            column = (ColumnRef) attr;
            column = findColumn(column);
            col = getColumn(column);
         }

         if(column != null && !column.isExpression() && !isColumnExists(column)) {
            continue;
         }

         int orderType = sorts[i].getOrder();

         if(orderType != XConstants.SORT_NONE) {
            String order = getOrder(orderType);
            nsql.insertOrderBy(0, col, order);
            nsql.clearSQLString();

            // keep the quoting of a column written as a quoted identifier, on the item,
            // another item may have the same text (Bug #77786)
            int bidx = attr instanceof AggregateRef || column == null ||
               column.isExpression() ? -1 : getQuotedSourceIndex(column, col);

            if(bidx >= 0) {
               nsql.getOrderByItems()[0].setQuoted(true, getQuotedSourceSegment(bidx));
            }
         }
      }

      sinfo.clear();

      AggregateInfo postAggregateInfo = getPostAggregateInfo();

      if(postAggregateInfo != null) {
         for(GroupRef group : postAggregateInfo.getGroups()) {
            SortRef sortRef =  new SortRef(group.getDataRef());
            sortRef.setOrder(XConstants.SORT_ASC);
            sinfo.addSort(sortRef);
         }
      }

      SortInfo postSortInfo = getPostSortInfo();

      if(postSortInfo != null) {
         for(SortRef sort : postSortInfo.getSorts()) {
            sinfo.addSort(sort);
         }
      }

      return true;
   }

   /**
    * Get the sorting column of table.
    */
   protected SortInfo getSortInfo() throws Exception {
      return getTable().getSortInfo();
   }

   /**
    * Merge select clause.
    * @return <tt>true</tt> if fully merged, <tt>false</tt> otherwise.
    */
   protected boolean mergeSelect() throws Exception {
      UniformSQL nsql = getUniformSQL();
      XSelection nselection = nsql.getSelection();
      XSelection bselection = nsql.getBackupSelection();
      ColumnSelection columns = getTable().getColumnSelection();
      hiddenSelected = false;

      // group by already merged? the selection is ok now
      if(nselection.getColumnCount() > 0) {
         for(int i = 0; i < columns.getAttributeCount(); i++) {
            ColumnRef column = (ColumnRef) columns.getAttribute(i);
            column.setProcessed(true);
         }

         return true;
      }

      boolean all = true;
      ColumnSelection oldUsed = used == null ? new ColumnSelection() : used.clone(true);

      if(used != null) {
         used.clear();
      }

      for(int i = 0; i < columns.getAttributeCount(); i++) {
         ColumnRef column = (ColumnRef) columns.getAttribute(i);

         if(!column.isVisible() && !column.isHiddenParameter()) {
            column.setProcessed(true);
            continue;
         }

         boolean added = addUsedColumn(column, columns);

         // support script expression basing on invisible sql expression
         if(!added && column.isExpression()) {
            Enumeration<DataRef> iterator = column.getExpAttributes();

            while(iterator.hasMoreElements()) {
               DataRef ref = iterator.nextElement();
               int index = columns.indexOfAttribute(ref);

               if(index >= 0) {
                  ColumnRef column2 = (ColumnRef) columns.getAttribute(index);

                  if(column2.isExpression() && !column2.isVisible()) {
                     addUsedColumn(column2, columns);
                  }
               }
            }
         }

         all = false;
      }

      for(int i = 0; i < oldUsed.getAttributeCount(); i++) {
         ColumnRef column = (ColumnRef) oldUsed.getAttribute(i);
         used.addAttribute(column);
      }

      boolean ainfoMergeable = isAggregateInfoMergeable();

      for(int i = 0; i < used.getAttributeCount(); i++) {
         ColumnRef column = (ColumnRef) used.getAttribute(i);
         int count = nselection.getColumnCount();

         if(mergeColumn(nselection, column, ainfoMergeable)) {
            column.setProcessed(true);

            // a hidden column (e.g. the base of a script column) added to the sql selection
            if(!column.isVisible() && !column.isHiddenParameter() &&
               nselection.getColumnCount() > count)
            {
               hiddenSelected = true;
            }

            if(!nsql.isParseSQL() || !nsql.isLossy()) {
               // need to make sure newly added columns are in final sql string. (59902)
               nsql.clearSQLString();
            }
         }
      }

      // make sure order-by columns are on the selected if it's an expression
      Object[] orders = nsql.getOrderByFields();

      for(int i = 0; orders != null && i < orders.length; i++) {
         String fld = orders[i].toString();
         int nidx = nselection.indexOfColumn(fld);
         int bidx = bselection.indexOfColumn(fld);

         if(nidx < 0 && bidx >= 0) {
            String alias = bselection.getAlias(bidx);
            String col = bselection.getColumn(bidx);

            // @by mikec, if the orderby item is used in new columnselection
            // but only alias be changed, we should change the orderby item
            // to make it in sync.
            // and if the orderby item is used in old columnselection with alias
            // but not selected in new columnselection, we replace the
            // orderby item with the column name itself.
            int ncol = nselection.indexOfColumn(col);
            String nalias = (ncol >= 0) ? nselection.getAlias(ncol) : col;

            if(nalias != null && Tool.equals(alias, fld) && !Tool.equals(fld, nalias)) {
               String order = nsql.getOrderBy(orders[i]);
               nsql.replaceOrderBy(orders[i], order, nalias, order);
               nsql.clearSQLString();
            }
            else if(!isQualifiedName(col) && !isSubQuery()) {
               nidx = nselection.addColumn(col);
               nselection.setExpression(nidx, bselection.isExpression(bidx));
               nsql.clearSQLString();

               // keep the quoting of a column written as a quoted identifier (Bug #77786)
               if(nselection instanceof JDBCSelection && bselection instanceof JDBCSelection &&
                  !bselection.isExpression(bidx) && ((JDBCSelection) bselection).isQuoted(bidx))
               {
                  ((JDBCSelection) nselection).setQuoted(
                     nidx, ((JDBCSelection) bselection).getQuotedColumn(bidx));
               }

               if(alias != null) {
                  nselection.setAlias(nidx, alias, getColumnAliasQuote());
               }
            }
         }
      }

      return all;
   }

   /**
    * Merge others.
    * @param vars the specified variable table.
    */
   protected void mergeOthers(VariableTable vars) throws Exception {
      TableAssembly table = getTable();
      UniformSQL nsql = getUniformSQL();

      // merge distinct
      boolean distinct = table.isDistinct();
      SQLHelper helper = getSQLHelper(nsql);
      boolean disorder = helper.supportsOperation(SQLHelper.DISTINCT_ORDERBY);
      SortInfo sortInfo = getTable().getSortInfo();

      if(!distinct || disorder || sortInfo.isEmpty()) {
         boolean tableDistinct = distinct;
         distinct = (nsql.isDistinct() && ginfo.isEmpty()) || distinct;
         nsql.setDistinct(distinct && getAggregateInfo().isEmpty());

         // the sql distinct covers a hidden column too, so rows that are equal on the
         // visible columns may remain. keep the flag for the distinct on the visible
         // columns after the query (AssetQuery.getDistinctTableLens). (82380)
         table.setDistinct(tableDistinct && nsql.isDistinct() && hiddenSelected);
      }

      // aggregate info post processed? do not apply max rows
      int max = getSourceMaxRows();

      if(max > 0) {
         String wflag = wquery ? SQLHelper.WHERE_SUBQUERY : null;
         boolean correlated =
            (squeryop & XCondition.CORRELATED) == XCondition.CORRELATED;
         squeryop = squeryop & (~XCondition.CORRELATED);

         // top level query maxrows enforced by jdbc connection
         if(helper.supportsOperation(SQLHelper.MAXROWS, wflag) &&
            (isSubQuery() || helper.isApplyMaxRowsToTopLevel()) &&
            (!wquery || (squeryop == XCondition.ONE_OF && !correlated)))
         {
            nsql.setHint(UniformSQL.HINT_OUTPUT_MAXROWS, max + "");
            TableAssemblyInfo info = table.getTableInfo();

            if(info != null) {
               nsql.setHint(UniformSQL.HINT_USER_MAXROWS, info.isUserMaxRows());
            }
         }

         vars.put(XQuery.HINT_MAX_ROWS, max + "");
      }
      else {
         vars.remove(XQuery.HINT_MAX_ROWS);
      }
   }

   /**
    * Check if should ignore max rows setting.
    */
   protected boolean ignoreMaxRows(VariableTable vars) throws Exception {
      return "true".equals(vars.get(XQuery.HINT_IGNORE_MAX_ROWS));
   }

   /**
    * Get the max row count to apply to the source fetch. This is
    * <tt>getMaxRows(false)</tt>, except that no limit is applied when the sort
    * or the distinct of the table still runs in memory after the fetch: cutting
    * the source to N rows before the sort would return the first N stored rows
    * instead of the first N sorted rows. The post max rows
    * (<tt>getMaxRows(true)</tt>) is applied after the sort.
    * @return the max row count of the source fetch.
    */
   protected int getSourceMaxRows() throws Exception {
      // check getMaxRows(false) first: it is ALL when an aggregate is present,
      // so isSortInfoMergeable() below never removes sorts from the sort info
      int max = getMaxRows(false);

      if(max <= 0) {
         return max;
      }

      // distinct not pushed to the source query, done in memory
      if(getTable().isDistinct()) {
         return MaxRowsTableLens.ALL;
      }

      if(hasActiveSort() && !isSortInfoMergeable()) {
         return MaxRowsTableLens.ALL;
      }

      return max;
   }

   /**
    * Check if the sort info of the table has a sort that changes the row order.
    */
   private boolean hasActiveSort() {
      for(SortRef sort : getTable().getSortInfo().getSorts()) {
         int order = sort.getOrder();

         if(order != XConstants.SORT_NONE && order != XConstants.SORT_ORIGINAL) {
            return true;
         }
      }

      return false;
   }

   /**
    * Get the max row count.
    * @param post <tt>true</tt> if is post process, <tt>false</tt>
    * otherwise.
    * @return the max row count.
    */
   protected int getMaxRows(boolean post) throws Exception {
      if(!post && !getAggregateInfo().isEmpty()) {
         return MaxRowsTableLens.ALL;
      }

      if(!post && !getPreConditionList().isEmpty()) {
         return MaxRowsTableLens.ALL;
      }

      if(!post && !getRankingConditionList().isEmpty()) {
         return MaxRowsTableLens.ALL;
      }

      VariableTable vars = box.getVariableTable();
      vars = vars == null ? new VariableTable() : vars;

      if(ignoreMaxRows(vars)) {
         return MaxRowsTableLens.ALL;
      }

      int dmax = 0;
      int max = getDefinedMaxRows();

      // merge max preview/runtime rows from env
      if(!isSubQuery()) {
         if((mode & AssetQuerySandbox.RUNTIME_MODE) != 0) {
            dmax = Util.getQueryRuntimeMaxrow();
         }
         else if(box.getAdditionalVariableProvider() != null) {
            dmax = box.getWorksheet().getWorksheetInfo().getDesignMaxRows();
         }
         // browse data max rows controlled in BrowseDataController
         else if((mode & AssetQuerySandbox.BROWSE_MODE) != AssetQuerySandbox.BROWSE_MODE) {
            dmax = box.getWorksheet().getWorksheetInfo().getPreviewMaxRow();
         }

         try {
            String str = (String) vars.get(XQuery.HINT_MAX_ROWS);

            if(str != null) {
               int max2 = Integer.parseInt(str);
               String defaultFlag = (String) vars.get(XQuery.HINT_DEFAULT_MAX_ROWS);

               if(defaultFlag != null && defaultFlag.equals("true")) {
                  max2 = Math.min(max2, max);
               }

               if(max2 > 0) {
                  max = max2;
               }
            }
         }
         catch(Exception ex) {
            // ignore it
         }
      }

      if(dmax > 0) {
         max = max > 0 ? Math.min(max, dmax) : dmax;
      }

      if(post && mode == AssetQuerySandbox.LIVE_MODE) {
         int max0 = box.getWorksheet().getWorksheetInfo().getDesignMaxRows();

         if(max0 > 0) {
            max = max > 0 ? Math.min(max0, max) : max0;
         }
      }

      // Feature #39140, always respect the global row limit
      return Util.getQueryLocalRuntimeMaxrow(max);
   }

   /**
    * Get the user defined max rows.
    * @return the user defined max rows.
    */
   protected int getDefinedMaxRows() throws Exception {
      return getDefinedMaxRows(true);
   }

   /**
    * Get the user defined max rows.
    *
    * @param maxRowsSupported true if the datasource supports maxrows, false otherwise.
    *
    * @return the user defined max rows.
    */
   protected int getDefinedMaxRows(boolean maxRowsSupported) throws Exception {
      TableAssembly table = getTable();
      boolean runtime = (mode & AssetQuerySandbox.RUNTIME_MODE) != 0;
      boolean livetime = (mode & AssetQuerySandbox.LIVE_MODE) != 0;
      int max = runtime ? table.getMaxRows() : table.getMaxDisplayRows();

      // @by larryl, if runtime limit is set, showing more rows in live view is
      // counter-intuitive and give people the impression it doesn't work.
      if(!runtime) {
         if(max <= 0) {
            max = table.getMaxRows();
         }
         else {
            int runtimeMax = table.getMaxRows();

            if(runtimeMax > 0) {
               max = Math.min(max, runtimeMax);
            }
         }
      }

      // for live time, do not return too many rows to display, for this table
      // is most likely to be a sub table, but end user wants to verify whether
      // data is correct. If too many rows returned, user experience is bad
      // @by larryl, don't force a max row in design mode of vs, otherwise the
      // design mode could be useless for analyzing data. Also, since we
      // already have a setting for max rows in ws, this really shouldn't
      // be necessary.
      if(!runtime && max <= 0 && (!isSubQuery() || !(table instanceof ComposedTableAssembly))) {
         XQuery query = getQuery();
         boolean unsupported = false;

         if(query != null) {
            SQLHelper helper = SQLHelper.getSQLHelper(query.getDataSource(), box.getUser());
            String product = SQLHelper.getProductName(query.getDataSource());
            unsupported = "mysql".equalsIgnoreCase(product);

            if(!unsupported && helper != null) {
               unsupported = !helper.supportsOperation(SQLHelper.MAXROWS);
            }
         }

         // fix bug1323451696384, for live time, we will always use the default maxrows.
         // if source doesn't support maxRows, don't use display max rows in live mode.
         // otherwise the (e.g. union) query will not be mergeable and sql expressions
         // will fail. (50847)
         if(!unsupported || livetime && maxRowsSupported) {
            boolean browse = (mode & AssetQuerySandbox.BROWSE_MODE) == AssetQuerySandbox.BROWSE_MODE;
            boolean vs = box.getAdditionalVariableProvider() != null;

            // in live mode of vs queries, we should use the max rows
            // explicitly set by the user (e.g. 0)
            if(vs && livetime) {
               if(!isDriversDataCached() && maxRowsSupported) {
                  max = box.getWorksheet().getWorksheetInfo().getDesignMaxRows();
               }
            }
            else {
               max = box.getMaxRows();
            }

            // increase max rows in browse mode so values won't be lost in dropdown. (54103)
            if(max > 0 && browse) {
               max *= 100;
            }
         }
      }

      // Feature #39140, always respect the global row limit
      return Util.getQueryLocalRuntimeMaxrow(Math.max(0, max));
   }

   /**
    * Check if the target column is an aggregate expression column.
    */
   protected boolean isAggregateExpression(ColumnRef column) {
      if(!column.isExpression()) {
         return false;
      }

      // Bug #82381, a SQL expression is computed per detail row before the summary, so it
      // can be selected even when an aggregate reads the same columns, unless its own SQL
      // text is an aggregate (e.g. max(field['x'])), which can't sit next to detail columns
      if(column.isSQL() && column.getDataRef() instanceof ExpressionRef eref &&
         eref.getExpression() != null && !JDBCUtil.isAggregateExpression(eref.getExpression()))
      {
         return false;
      }

      AggregateInfo ainfo = getAggregateInfo();
      ColumnSelection columns = getTable().getColumnSelection();

      for(AttributeRef attr : getContainedAttributes(column, false)) {
         int idx = columns.indexOfAttribute(attr);

         if(idx < 0) {
            return false;
         }

         ColumnRef tcol = (ColumnRef) columns.getAttribute(idx);

         if(ainfo.getAggregate(tcol) != null) {
            return true;
         }
      }

      return false;
   }

   /**
    * Merge a column to the new selection.
    * @param nselection the specified new selection.
    * @param column the specified attribute.
    */
   protected final void mergeColumn(XSelection nselection, ColumnRef column) {
      mergeColumn(nselection, column, true);
   }

   /**
    * Merge a column to the new selection.
    * @param nselection the specified new selection.
    * @param column the specified attribute.
    */
   protected boolean mergeColumn(XSelection nselection, ColumnRef column,
      boolean isAggregateInfoMergeable)
   {
      if(!isAggregateInfoMergeable && isAggregateExpression(column)) {
         return false;
      }

      // check if the column is removed by vpm
      if(!column.isExpression() && !isColumnExists(column)) {
         return false;
      }

      // check if the contained column is removed by vpm
      if(column.isExpression()) {
         try {
            if(!isSourceMergeable()) {
               return false;
            }
         }
         catch(Exception ignore) {
         }

         ColumnSelection columns = getTable().getColumnSelection();

         for(AttributeRef attr : getContainedAttributes(column, false)) {
            int idx = columns.indexOfAttribute(attr);

            if(idx < 0) {
               return false;
            }

            ColumnRef tcol = (ColumnRef) columns.getAttribute(idx);

            if(!tcol.isExpression() && !isColumnExists(tcol)) {
               return false;
            }
         }
      }

      String col = getColumn(column);

      if(col == null) {
         return false;
      }

      String alias = getAlias(column);
      alias = Tool.equals(col, alias) ? null : alias;
      int index = nselection.addColumn(col);
      nselection.setExpression(index, column.isExpression() || column.isQueryExpressionField() ||
         isNiladicKeywordSource(column, col));

      if(alias != null) {
         nselection.setAlias(index, alias, getColumnAliasQuote());
      }

      // keep the quoting of a column written as a quoted identifier (Bug #77786)
      int bidx = column.isExpression() ? -1 : getQuotedSourceIndex(column, col);

      if(bidx >= 0 && nselection instanceof JDBCSelection) {
         ((JDBCSelection) nselection).setQuoted(index, getQuotedSourceSegment(bidx));
      }

      if(!column.isExpression() && isQualifiedName(col)) {
         String tname = getMergedTableName(column);

         if(tname != null) {
            String colname = (alias != null) ? alias : col;
            ((JDBCSelection) nselection).setTable(colname, tname);
         }
      }

      XMetaInfo minfo = getXMetaInfo(column, column);
      minfo = fixMetaInfo(minfo, column, column);

      if(minfo != null) {
         nselection.setXMetaInfo(index, minfo);
      }

      DataRef ref = column.getDataRef();

      // must be expression
      if(ref instanceof DataRefWrapper) {
         ref = ((DataRefWrapper) ref).getDataRef();

         if(ref instanceof AttributeRef) {
            AttributeRef bref = (AttributeRef) ref;
            String bcol = getColumn(bref);
            nselection.setBaseColumn(col, bcol);
         }
      }

      return true;
   }

   /**
    * Get the meta info of one column.
    * @param column the specified column ref.
    * @param original the top-level original column ref.
    * @return the meta info of the column ref, <ttt>null</tt> otherwise.
    */
   public XMetaInfo getXMetaInfo(ColumnRef column, ColumnRef original) {
      return null;
   }

   /**
    * Check if the column should be added to the merged selection. This method
    * should return false if the column doesn't exist in the query at all. For
    * example, the column may be removed by vpm and all reference to it should
    * be eliminated in the query.
    */
   protected boolean isColumnExists(DataRef column) {
      return true;
   }

   /**
    * Check if a column is part of a selection.
    */
   protected boolean isColumnOnSelection(DataRef column, XSelection sel) {
      String attr = column.getAttribute();

      if(attr == null) {
         return true;
      }

      attr = attr.toLowerCase();

      for(int j = 0; j < sel.getColumnCount(); j++) {
         String col = sel.getLowerCaseColumn(j);
         String alias = sel.getAlias(j);

         if(col.equals(attr) || col.endsWith("." + attr) || alias != null && alias.equalsIgnoreCase(attr)) {
            return true;
         }
      }

      return false;
   }

   /**
    * Merge an aggregate to the new selection.
    * @param nselection the specified new selection.
    * @param aggregates the specified aggregates.
    */
   protected void mergeAggregates(XSelection nselection, AggregateRef[] aggregates) {
      if(aggregates.length == 0) {
         return;
      }

      ColumnSelection columns = getTable().getColumnSelection();
      int idx = columns.indexOfAttribute(aggregates[0].getDataRef());

      for(int i = 0; i < aggregates.length; i++) {
         AggregateRef aggregate = aggregates[i];
         ColumnRef column = (ColumnRef) aggregate.getDataRef();
         column = findColumn(column);

         // column hide by vpm?
         if(column != null && !column.isExpression() && !isColumnExists(column)) {
            continue;
         }

         String col = getAggregateExpression(aggregate);
         String alias = getAlias(column);
         alias = Tool.equals(col, alias) ? null : alias;

         if(alias == null) {
            alias = column.getAttribute();

            if(requiresUpperCasedAlias(alias)) {
               alias = alias.toUpperCase();
            }
         }

         int index = nselection.addColumn(col);
         nselection.setExpression(index, column.isExpression() || column.isQueryExpressionField());
         nselection.setAlias(index, alias);
         ((JDBCSelection) nselection).setAggregate(col, true);
         String ocol = getColumn(column);
         nselection.setOriginalColumn(index, ocol);

         // the aggregate of a qualified column written as a quoted identifier
         // (sum(o."Mixed")), as the parser records it (Bug #77786)
         int bidx = column.isExpression() || aggregate.getSecondaryColumn() != null ?
            -1 : getQuotedSourceIndex(column, ocol);

         if(bidx >= 0) {
            ((JDBCSelection) nselection).setQuotedAggregate(index, getQuotedSourceSegment(bidx));
         }

         // if there is more than one aggregate for any data ref column,
         // we need to replace the column ref with two alias column refs
         // in the column selection
         if(aggregates.length > 1) {
            if(i == 0) {
               columns.removeAttribute(idx);
            }

            columns.addAttribute(idx + i, column);
         }

         XMetaInfo minfo = getXMetaInfo(column, column);

         // do not apply auto drill on aggregated column
         if(minfo != null) {
            minfo.setXDrillInfo(null);
            nselection.setXMetaInfo(index, minfo);
         }
      }
   }

   /**
    * Add one used column.
    * @param column the specified column.
    * @param columns the specified column selection.
    */
   private boolean addUsedColumn(ColumnRef column, ColumnSelection columns) {
      if(isColumnMergeable(column)) {
         if(!used.containsAttribute(column)) {
            used.addAttribute(column);
         }

         return true;
      }
      else {
         for(AttributeRef attr : getContainedAttributes(column)) {
            int index = columns.indexOfAttribute(attr);

            if(index < 0) {
               continue;
            }

            ColumnRef added = (ColumnRef) columns.getAttribute(index);

            if(!used.containsAttribute(added)) {
               used.addAttribute(added);
            }
         }

         return false;
      }
   }

   /**
    * Check if there is any SQL expression.
    */
   protected List<String> getSQLExpressions() {
      return getTable().getColumnSelection().stream()
         .filter(column -> {
            ColumnRef colRef = (ColumnRef) column;
            return colRef.isSQL() && colRef.isExpression() &&
               colRef.getDataRef() instanceof ExpressionRef &&
               // ignore AliasDataRef
               ((ExpressionRef) colRef.getDataRef()).isExpressionEditable() &&
               ((ExpressionRef) colRef.getDataRef()).getExpression() != null;
         })
         .map(column -> getTable().getName() + "::" + column.getName())
         .collect(Collectors.toList());
   }

   /**
    * Check if the column selection is mergeable.
    * @return <tt>true</tt> if mergeable, <tt>false</tt> otherwise.
    */
   protected boolean isColumnSelectionMergeable() throws Exception {
      if(!isSourceMergeable()) {
         return false;
      }

      ColumnSelection columns = getTable().getColumnSelection();
      boolean existed = false;

      for(int i = 0; i < columns.getAttributeCount(); i++) {
         ColumnRef column = (ColumnRef) columns.getAttribute(i);

         if(!column.isVisible()) {
            continue;
         }

         if(!isColumnMergeable(column)) {
            return false;
         }

         existed = true;
      }

      return existed;
   }

   /**
    * Check if a column is mergeable.
    * @param column the specified column.
    * @return <tt>true</tt> if mergeable, <tt>false</tt> otherwise.
    */
   protected boolean isColumnMergeable(ColumnRef column) {
      return isAttributeMergeable(column);
   }

   /**
    * Check if an attribute is mergeable.
    * @param attr the specified attribute.
    * @return <tt>true</tt> if mergeable, <tt>false</tt> otherwise.
    */
   protected boolean isAttributeMergeable(DataRef attr) {
      ColumnRef column = findColumn(attr);

      if(!isMergeableDataType(column)) {
         return false;
      }

      if(!column.isExpression()) {
         return true;
      }

      if(!column.isSQL()) {
         return false;
      }

      DataRef ref = getBaseAttribute(column);

      if(!(ref instanceof ExpressionRef)) {
         return true;
      }

      ExpressionRef exp = (ExpressionRef) ref;

      if(exp instanceof SQLExpressionRef) {
         SQLExpressionRef sexp = (SQLExpressionRef) exp;
         UniformSQL sql = getUniformSQL();

         if(sql == null) {
            // The UniformSQL may not be built yet on an early mergeability probe. Most
            // SQLExpressionRefs (DateRangeRef/NumericRangeRef/NamedRangeRef) can't decide without the
            // dbtype the helper supplies, so stay conservative for them. A WindowExpressionRef is
            // unconditionally mergeable and DB-type-independent (its OVER(...) with field['..'] tokens
            // is always rewritable), so a null-SQL probe must not report it non-mergeable — doing so
            // froze the whole base query as non-mergeable depending on probe/build ordering, making a
            // sql=true expression layered over a window mirror intermittently fall back to in-memory
            // JS evaluation instead of SQL pushdown.
            return exp instanceof WindowExpressionRef;
         }

         SQLHelper helper = getSQLHelper(sql);
         sexp.setDBType(helper.getSQLHelperType());
         sexp.setDBVersion(helper.getProductVersion());
         return sexp.isMergeable();
      }

      // expressions that refer to each other (a = field['b'], b = field['a']) are not mergeable
      if(!mergeableVisiting.add(exp)) {
         return false;
      }

      try {
         if(!isExpressionMergeable(exp)) {
            return false;
         }

         return getExpressionColumn(exp, format, false) != null;
      }
      finally {
         mergeableVisiting.remove(exp);
      }
   }

   /**
    * Check if the expression is mergeable.
    * @param expRef the specified expression.
    * @return <tt>true</tt> if mergeable, <tt>false</tt> otherwise.
    */
   protected boolean isExpressionMergeable(ExpressionRef expRef) {
      String exp = expRef == null ? "" :
         ExpressionRef.getSQLExpression(true, expRef.getExpression());

      if(exp.length() == 0) {
         return true;
      }

      // do not check too carefully
      /*
      for(int i = 0; i < exp.length(); i++) {
         char c = exp.charAt(i);

         if(c == '[') {
            for(int j = i - FIELD.length; j < i; j++) {
               // not field['xxx'] pattern?
               if(j < 0 || exp.charAt(j) != FIELD[j - i + FIELD.length]) {
                  return false;
               }
            }
         }
      }
      */

      // parameters should run in script not sql
      if(exp.contains("parameter.") && PARAMTER_PATTERN.matcher(exp).find()) {
         return false;
      }

      // check if the contained columns are mergeable
      int start;
      int end;

      while((start = exp.indexOf("field['")) != -1) {
         end = exp.length() <= start + 7 ? -1 : exp.indexOf("']", start + 7);

         if(end == -1) {
            break;
         }

         if(start + 7 > end) {
            break;
         }

         String name = exp.substring(start + 7, end);
         int index = name.lastIndexOf('.');

         String entity = index == -1 ? null : name.substring(0, index);
         String attr = index == -1 ? name : name.substring(index + 1);

         AttributeRef attribute = new AttributeRef(entity, attr);
         DataRef ref = convertAttributeInExpression(attribute, expRef);

         if(ref == null) {
            attribute = new AttributeRef(null, entity + "." + attr);
            ref = convertAttributeInExpression(attribute, expRef);
         }

         if(ref != null && !isAttributeMergeable(ref)) {
            return false;
         }

         exp = exp.substring(end + 2);
      }

      return true;
   }

   /**
    * Find the expression column that a column of the table of this query stands for,
    * following the tables between them: a mirror table to its source, a join or
    * concatenation table to the sub-table named by the entity of the column, in any nesting
    * (mirror of join, join of mirror, concatenation of joins...). Bug #83026, #83087.
    * @return the expression column, or null if the column is not a mirrored expression, or
    * it cannot be traced (the same as a column that is not an expression).
    */
   private ColumnRef getMirroredExpression(ColumnRef column) {
      return traceMirroredColumn(column, false);
   }

   /**
    * Check if a column of the table of this query is the output of an aggregate of the table
    * it mirrors (through any mirror/join/concatenation nesting). The sql type of such a column
    * is not that of a database column (Bug #82976).
    */
   private boolean isMirroredAggregate(ColumnRef column) {
      return getMirroredAggregate(column) != null;
   }

   /**
    * Get the aggregate whose output a column of the table of this query is (see
    * isMirroredAggregate), or null if it is not the output of an aggregate.
    */
   private AggregateRef getMirroredAggregate(ColumnRef column) {
      AggregateRef[] aggregate = new AggregateRef[1];
      traceMirroredColumn(column, true, aggregate);
      return aggregate[0];
   }

   /**
    * Bug #82976: the sql type of the output of an aggregate that keeps the type of its column
    * (MAX, MIN) of a character column. The database returns text there (PostgreSQL has no
    * operator between text and double precision), so a number compared with it is bound as
    * the text it is, as for the column itself. VARCHAR for any character type, the type the
    * condition values are converted for. -1 for any other aggregate, which yields a number.
    */
   private int getCharacterAggregateSqlType(AggregateRef aggregate) {
      AggregateFormula formula = aggregate == null ? null : aggregate.getFormula();

      if(!AggregateFormula.MAX.equals(formula) && !AggregateFormula.MIN.equals(formula)) {
         return -1;
      }

      DataRef base = getBaseAttribute(aggregate.getDataRef());

      if(!(base instanceof AttributeRef attr) || !attr.isSqlTypeSet()) {
         return -1;
      }

      return switch(attr.getSqlType()) {
         case java.sql.Types.CHAR, java.sql.Types.VARCHAR, java.sql.Types.LONGVARCHAR,
            java.sql.Types.NCHAR, java.sql.Types.NVARCHAR, java.sql.Types.LONGNVARCHAR ->
            java.sql.Types.VARCHAR;
         default -> -1;
      };
   }

   /**
    * Check if a condition compares for equality (= and one of, or their negation), the only
    * operations whose number is bound as text on a text column (see ConditionListHandler).
    */
   private static boolean isTextComparable(Condition cond) {
      return cond != null && (cond.getOperation() == XCondition.EQUAL_TO ||
         cond.getOperation() == XCondition.ONE_OF);
   }

   private ColumnRef traceMirroredColumn(ColumnRef column, boolean aggregate) {
      return traceMirroredColumn(column, aggregate, null);
   }

   private ColumnRef traceMirroredColumn(ColumnRef column, boolean aggregate,
                                         AggregateRef[] aggregateOut)
   {
      TableAssembly table = getTable();

      for(int depth = 0; column != null && depth < 32; depth++) {
         DataRef base = getBaseAttribute(column);

         if(!(base instanceof AttributeRef attr)) {
            return null;
         }

         TableAssembly source;

         if(table instanceof MirrorTableAssembly mirror &&
            mirror.getAssembly() instanceof TableAssembly msource)
         {
            source = msource;
         }
         else if(table instanceof CompositeTableAssembly composite) {
            // the entity of a column of a join/concatenation names the sub-table it is from
            TableAssembly[] subs = composite.getTableAssemblies(true);
            source = null;

            for(int i = 0; subs != null && attr.getEntity() != null && i < subs.length; i++) {
               if(subs[i] != null && attr.getEntity().equals(subs[i].getName())) {
                  source = subs[i];
                  break;
               }
            }

            if(source == null) {
               return null;
            }
         }
         else {
            return null;
         }

         ColumnSelection cols = source.getColumnSelection(aggregate && source.isAggregate());
         DataRef found = cols.getAttribute(attr.getAttribute());

         if(found == null) {
            found = cols.getAttribute(attr.getName());
         }

         // the outer name of an aliased column is its alias
         for(int i = 0; found == null && i < cols.getAttributeCount(); i++) {
            DataRef col = cols.getAttribute(i);

            if(col instanceof ColumnRef cref && cref.getAlias() != null &&
               (cref.getAlias().equals(attr.getAttribute()) ||
                cref.getAlias().equals(attr.getName())))
            {
               found = col;
            }
         }

         if(!(found instanceof ColumnRef scol)) {
            return null;
         }

         AggregateRef sagg = aggregate && source.isAggregate() ?
            source.getAggregateInfo().getAggregate(scol) : null;

         if(aggregate ? sagg != null : getBaseAttribute(scol).isExpression()) {
            if(aggregateOut != null) {
               aggregateOut[0] = sagg;
            }

            return scol;
         }

         column = scol;
         table = source;
      }

      return null;
   }

   /**
    * Check if a Float condition value compared in the SQL with an expression on this
    * column (an expression column or an aggregate) may be bound as the decimal it was
    * typed as. The expression itself has no sql type (Bug #82379), so use the columns it
    * is built on: true only when there is at least one and each has a known sql type that
    * is not REAL. A REAL value only matches a Float bound as a REAL, and a column of an
    * unknown type is left as before (bug #82410).
    *
    * <p>An expression declared as float yields a REAL, so a Float must stay a Float even
    * when it is built on decimal columns, e.g. CAST(discount AS REAL) over a NUMERIC column
    * (Bug #83055). The declared type is the only signal; a decimal-yielding expression
    * declared as float (e.g. a plain reference of a NUMERIC or double precision column) is
    * bound as a Float as well, as before bug #82410. The shortcut is for expression columns
    * only: a plain physical column declared as float may be a double precision column
    * (JDBC FLOAT) that must still get a decimal.
    */
   private boolean isFloatAsDecimal(DataRef column) {
      DataRef base = column == null ? null : getBaseAttribute(column);

      if(base != null && base.isExpression() && XSchema.FLOAT.equals(column.getDataType())) {
         return false;
      }

      if(base == null || !base.isExpression() && !(base instanceof AttributeRef)) {
         return false;
      }

      List<AttributeRef> attrs = base.isExpression() ?
         getContainedAttributes(column) : List.of((AttributeRef) base);

      if(attrs == null || attrs.isEmpty()) {
         return false;
      }

      for(AttributeRef attr : attrs) {
         if(attr == null || !attr.isSqlTypeSet() || attr.getSqlType() == java.sql.Types.REAL) {
            return false;
         }
      }

      return true;
   }

   /**
    * Check if a column is an expression built only on REAL columns (at least one, each of a
    * known sql type REAL). DB2 types such an expression (e.g. real_col * 1) as a double that
    * holds the widened REAL values, so a Float condition value is then bound as the widened
    * double, see XExpression.isFloatAsReal() (Bug #83055).
    */
   private boolean isAllRealExpression(DataRef column) {
      DataRef base = column == null ? null : getBaseAttribute(column);

      if(base == null || !base.isExpression()) {
         return false;
      }

      List<AttributeRef> attrs = getContainedAttributes(column);

      if(attrs == null || attrs.isEmpty()) {
         return false;
      }

      for(AttributeRef attr : attrs) {
         if(attr == null || !attr.isSqlTypeSet() || attr.getSqlType() != java.sql.Types.REAL) {
            return false;
         }
      }

      return true;
   }

   /**
    * Get the contained attributes from an attribute.
    * @param attr the specified attribute.
    * @return the contained attributes.
    */
   protected List<AttributeRef> getContainedAttributes(DataRef attr) {
      return getContainedAttributes(attr, true);
   }

   /**
    * Get the contained attributes from an attribute.
    * @param attr the specified attribute.
    * @param vonly <tt>true</tt> if only valid attributes should be returned,
    * <tt>false</tt> otherwise.
    * @return the contained attributes.
    */
   protected List<AttributeRef> getContainedAttributes(DataRef attr, boolean vonly) {
      return getContainedAttributes(attr, vonly, Collections.newSetFromMap(new IdentityHashMap<>()));
   }

   /**
    * @param visiting the expressions being resolved, used to stop expressions that refer to
    *                 each other from recursing forever (Bug #81206).
    */
   private List<AttributeRef> getContainedAttributes(DataRef attr, boolean vonly,
                                                     Set<DataRef> visiting)
   {
      ColumnRef column = attr instanceof ColumnRef ? (ColumnRef) attr : null;
      attr = getBaseAttribute(attr);
      List<AttributeRef> list = null;

      if(attr.isExpression()) {
         String expr = attr instanceof ExpressionRef ? ((ExpressionRef) attr).getExpression() : null;

         if(expr != null) {
            list = expr2Attrs.get(expr);
         }

         if(list == null) {
            if(!visiting.add(attr)) {
               // circular reference between expressions, nothing more to contribute
               return new ArrayList<>();
            }

            try {
               list = getExprAttributes(attr, vonly, column, visiting);
            }
            finally {
               visiting.remove(attr);
            }
         }

         if(expr != null) {
            expr2Attrs.put(expr, list);
         }
      }
      else {
         list = new ArrayList<>();
         list.add((AttributeRef) attr);
      }

      return list;
   }

   private List<AttributeRef> getExprAttributes(DataRef attr, boolean vonly, ColumnRef column,
                                                 Set<DataRef> visiting)
   {
      List<AttributeRef> list = new ArrayList<>();
      Enumeration iter = column != null ? column.getExpAttributes() : attr.getAttributes();

      while(iter.hasMoreElements()) {
         DataRef ref = (DataRef) iter.nextElement();

         if(ref instanceof ExpressionRef) {
            list.addAll(getContainedAttributes(ref, vonly, visiting));
            continue;
         }

         AttributeRef attr2 = (AttributeRef) ref;

         if(attr2 == null) {
            continue;
         }

         ref = convertAttributeInExpression(attr2, attr);

         if(ref instanceof ExpressionRef && ref != attr) {
            list.addAll(getContainedAttributes(ref, vonly, visiting));
            continue;
         }

         if(!(ref instanceof AttributeRef) && vonly) {
            continue;
         }

         attr2 = ref instanceof AttributeRef ? (AttributeRef) ref : null;

         if(attr2 != null) {
            list.add(attr2);
         }
      }

      return list;
   }

   /**
    * Get the base attibute of an attribute.
    * @param attr the specified attribute.
    * @return the base attibute of the attibute.
    */
   protected DataRef getBaseAttribute(DataRef attr) {
      return AssetUtil.getBaseAttribute(attr);
   }

   /**
    * Get attribute from data ref for getting XMetaInfo.
    */
   protected DataRef getRefForXMetaInfo(DataRef column) {
      DataRef ref = getBaseAttribute(column);

      if(ref instanceof AliasDataRef) {
         ref = ((AliasDataRef) ref).getDataRef();
      }

      if(ref instanceof DateRangeRef) {
         ref = ((DateRangeRef) ref).getDataRef();
      }

      if(ref instanceof ExpressionRef) {
         ExpressionRef eref = (ExpressionRef) ref;
         String exp = eref.getExpression();

         if(exp == null) {
            return null;
         }

         // for expression ref, only parse expression matchs "field['%']"
         // fix bug1255160701725
         int start = exp.startsWith("field['") ? 7 : -1;
         int end = exp.endsWith("']") ? exp.length() - 2 : -1;
         String name = start >= 0 && end >= 0 ? exp.substring(start, end) : null;
         if(name == null) {
            return null;
         }

         int dot = name == null ? -1 : name.lastIndexOf('.');
         String entity = dot >= 0 ? name.substring(0, dot) : null;
         String attribute = dot >= 0 ? name.substring(dot + 1) : name;
         ref = new AttributeRef(entity, attribute);
      }

      return ref;
   }

   /**
    * Get the string representation of an attribute.
    * @param attr the specified attribute.
    * @return the string representation of the attribute.
    */
   protected static String getAttributeString(DataRef attr) {
      return AssetUtil.getAttributeString(attr);
   }

   /**
    * Get the string representation of an aggregate.
    * @param aggregate the specified aggregate.
    * @return the string representation of the aggregate.
    */
   private String getAggregateExpression(AggregateRef aggregate) {
      UniformSQL sql = getUniformSQL();
      final SQLHelper helper = (sql == null) ? null : getSQLHelper(sql);

      AggregateHelper ahelper = new AggregateHelper() {
         @Override
         public String getColumnString(DataRef column) {
            return PreAssetQuery.this.getColumnString((ColumnRef) column);
         }

         @Override
         public String getDBType() {
            return helper == null ? null : helper.getSQLHelperType();
         }

         @Override
         public String getAggregateFunction(String func) {
            return helper.getAggregateFunction(func);
         }
      };

      // the type of the column as resolved from the table, the aggregate's own copy of the
      // reference may not carry the type (Bug #82390)
      DataRef dref = aggregate.getDataRef();

      if(dref instanceof ColumnRef) {
         dref = findColumn(dref);
      }

      // the source type, a column relabelled Double can still be BIGINT in the database
      // (Bug #83756)
      int sqlType = getIntegralSourceSqlType(dref);

      return aggregate.getExpression(ahelper, dref == null ? null : dref.getDataType(),
                                     sqlType);
   }

   /**
    * Get the java.sql.Types a column is built on, for the widening of a pushed aggregate. The
    * declared type of a column is only a label, so a column relabelled Double can still be an
    * integer in the database (Bug #83756). Besides the sql type of a physical column, an
    * expression column is resolved from the columns it contains or from a top level cast.
    * @return the sql type if known (an integral type, or <tt>Types.DECIMAL</tt> for any
    * known non-integral source), <tt>AggregateRef.UNKNOWN_SQL_TYPE</tt> if the source cannot
    * be resolved (a free sql column, a mirror, a viewsheet table), <tt>Types.NULL</tt> if
    * there is no column.
    */
   private int getIntegralSourceSqlType(DataRef dref) {
      if(dref == null) {
         return java.sql.Types.NULL;
      }

      if(dref instanceof ColumnRef && ((ColumnRef) dref).isSqlTypeSet()) {
         return knownSqlType(((ColumnRef) dref).getSqlType());
      }

      if(dref instanceof AttributeRef && ((AttributeRef) dref).isSqlTypeSet()) {
         return knownSqlType(((AttributeRef) dref).getSqlType());
      }

      DataRef base = getBaseAttribute(dref);

      if(base instanceof AttributeRef) {
         AttributeRef attr = (AttributeRef) base;
         return attr.isSqlTypeSet() ? knownSqlType(attr.getSqlType()) :
            AggregateRef.UNKNOWN_SQL_TYPE;
      }

      if(base == null || !base.isExpression()) {
         return AggregateRef.UNKNOWN_SQL_TYPE;
      }

      if(base instanceof ExpressionRef) {
         String expr = ((ExpressionRef) base).getExpression();
         int cast = AggregateRef.getCastIntegralSqlType(expr);

         if(cast != java.sql.Types.NULL) {
            return cast;
         }

         if(AggregateRef.isNonIntegralCast(expr)) {
            return java.sql.Types.DECIMAL;
         }
      }

      List<AttributeRef> attrs = getContainedAttributes(dref);

      if(attrs == null || attrs.isEmpty()) {
         return AggregateRef.UNKNOWN_SQL_TYPE;
      }

      int result = java.sql.Types.NULL;

      for(AttributeRef attr : attrs) {
         if(attr == null || !attr.isSqlTypeSet()) {
            return AggregateRef.UNKNOWN_SQL_TYPE;
         }

         if(!AggregateRef.isIntegralSqlType(attr.getSqlType())) {
            return java.sql.Types.DECIMAL;
         }

         // the widest member decides, an integer member can overflow an integer sum
         if(result == java.sql.Types.NULL || attr.getSqlType() == java.sql.Types.BIGINT) {
            result = attr.getSqlType();
         }
      }

      return result;
   }

   private static int knownSqlType(int type) {
      if(AggregateRef.isIntegralSqlType(type)) {
         return type;
      }

      // a type of NULL or OTHER carries no information
      return type == java.sql.Types.NULL || type == java.sql.Types.OTHER ?
         AggregateRef.UNKNOWN_SQL_TYPE : java.sql.Types.DECIMAL;
   }

   /**
    * Get a property formed (quoted if necessary) string from a column
    * reference.
    */
   private String getColumnString(ColumnRef column) {
      if(column == null) {
         return null;
      }

      column = findColumn(column);
      String path = getColumn(column);
      String col = path;

      if(!column.isExpression() && isQualifiedName(col)) {
         col = quoteColumn(col);
      }

      // keep the quoting of a column written as a quoted identifier (Bug #77786)
      int bidx = column.isExpression() ? -1 : getQuotedSourceIndex(column, path);

      if(bidx >= 0 && col != null) {
         col = quoteSourceColumn(path, col, getQuotedSourceSegment(bidx));
      }

      return col;
   }

   /**
    * Get the string representation of an order type.
    * @param order the specified order type.
    * @return the string representation of the order type.
    */
   protected String getOrder(int order) {
      return order == XConstants.SORT_ASC ? "asc" : "desc";
   }

   /**
    * Find a column.
    * @param column the specified column.
    * @return the refreshed column.
    */
   protected final ColumnRef findColumn(DataRef column) {
      ColumnRef ref = colmap.get(column);

      if(ref == null) {
         ColumnSelection columns = getTable().getColumnSelection();
         int index = columns.indexOfAttribute(column);

         if(index < 0) {
            ref = AssetUtil.getColumn(column);

            if(ref == null) {
               ref = new ColumnRef(column);
            }
         }
         else {
            ref = (ColumnRef) columns.getAttribute(index);
         }

         colmap.put(column, ref);
      }

      return ref;
   }

   /**
    * Merge the table assembly definition into the underneath query.
    */
   public void merge(VariableTable vars) throws Exception {
      this.ginfo = (AggregateInfo) getAggregateInfo().clone();
      ColumnSelection columns = getTable().getColumnSelection();

      for(int i = 0; i < columns.getAttributeCount(); i++) {
         ColumnRef column = (ColumnRef) columns.getAttribute(i);
         column.setProcessed(false);
      }

      if(!isSourceMergeable() || !isMergePreferred()) {
         mergeOrderBy();
         return;
      }

      JDBCQuery nquery = getQuery();
      UniformSQL nsql = getUniformSQL();

      // vpm condition will be applied in the query generation
      // process, we will not postpone the process for the query
      // might be a composite query contains sub queries, but we
      // should apply vpm condition to the sub queries instead
      nquery.setVPMEnabled(false);

      // clear select clause
      XSelection nselection = nsql.getSelection();
      XSelection bselection = (XSelection) nselection.clone();
      nsql.setBackupSelection(bselection);
      ((JDBCSelection) nselection).clear(false);

      // merge where clause
      mergeWhere(vars);

      // merge group by clause
      mergeGroupBy();

      // merge having clause
      mergeHaving(vars);

      // merge order by clause
      mergeOrderBy();

      // merge select clause
      mergeSelect();

      // merge from clause
      mergeFrom(vars);

      // merge properties
      mergeOthers(vars);
   }

   /**
    * Get pre condition list.
    */
   public ConditionList getPreConditionList() {
      if(preconds == null) {
         ConditionListWrapper pwrapper = getTable().getPreConditionList();
         ConditionList preconds0 = pwrapper.getConditionList();

         // ignore filtering? just remove all the conditions
         if(preconds0 != null && box.isIgnoreFiltering()) {
            preconds0.removeAllItems();
         }

         List list = new ArrayList();
         list.add(preconds0);
         list.add(getPreRuntimeConditionList());
         preconds = ConditionUtil.mergeConditionList(list, JunctionOperator.AND);
         preconds = preconds == null ? new ConditionList() : preconds;

         validateConditionList(preconds, false);
      }

      return preconds;
   }

   /**
    * Get ranking condition list.
    */
   protected ConditionList getRankingConditionList() {
      if(rankingconds == null) {
         ConditionListWrapper wrapper = getTable().getRankingConditionList();
         ConditionList conds = wrapper == null ? null : wrapper.getConditionList();
         ConditionListWrapper rwrapper = getTable().getRankingRuntimeConditionList();
         ConditionList rconds = rwrapper == null ? null : rwrapper.getConditionList();
         List<ConditionList> list = new ArrayList<>();
         list.add(conds);
         list.add(rconds);
         rankingconds = ConditionUtil.mergeConditionList(list, JunctionOperator.AND);
         rankingconds = rankingconds == null ? new ConditionList() : rankingconds;
      }

      return rankingconds;
   }

   /**
    * Get pre runtime condition list.
    * @return the pre runtime condition list.
    */
   protected ConditionList getPreRuntimeConditionList() {
      ConditionListWrapper rwrapper = getTable().getPreRuntimeConditionList();

      return rwrapper == null ? null : rwrapper.getConditionList();
   }

   /**
    * Validate the column selection.
    */
   public void validateColumnSelection() {
      boolean novalid = "true".equals(getTable().getProperty("no.validate"));

      if(novalid) {
         return;
      }

      ColumnSelection ncolumns = getDefaultColumnSelection();
      ColumnSelection columns = getTable().getColumnSelection();
      validateColumnSelection(ncolumns, columns, true, true, true, true);
      getTable().setColumnSelection(columns);
   }

   /**
    * Validate the column selection. Remove nonexistent columns and add
    * new columns.
    * @param defcols the new column selection of the table.
    * @param basecols the existing column selection of the table.
    * @param fkept <tt>true</tt> to keep formula, <tt>false</tt> otherwise.
    * @param check <tt>true</tt> to check if valid, <tt>false</tt> otherwise.
    * @param def <tt>true</tt> is the default column selection.
    * @param fixingAlias <tt>true</tt> to fix alias, <tt>false</tt> otherwise.
    */
   protected void validateColumnSelection(final ColumnSelection defcols,
                                          final ColumnSelection basecols,
                                          boolean fkept, final boolean check,
                                          boolean def, boolean fixingAlias)
   {
      if(!validColSel(defcols)) {
         return;
      }

      boolean dvisible = basecols.getAttributeCount() == 0 ||
         "true".equals(defcols.getProperty("public")) || box.isActive();
      AggregateInfo aggregateInfo = getTable().getAggregateInfo();
      boolean mv = MVTransformer.findMVTable(getTable()) != null;

      // remove not existent columns
      for(int i = basecols.getAttributeCount() - 1; i >= 0; i--) {
         ColumnRef column = (ColumnRef) basecols.getAttribute(i);

         if(check) {
            column.setValid(true);
         }

         int nidx = defcols.indexOfAttribute(column);

         if(nidx < 0 && (!column.isExpression() || !fkept)) {
            ColumnRef ncolumn = (ColumnRef)
               defcols.getAttribute(basecols.getAttribute(i).getName(), true);

            // if we are replacing data ref with the default, we try to maintain
            // the column order here, since the order may be very important.
            // such as the case where a table is unioned with another table, and
            // the columns must line up. (51940)
            if(ncolumn != null && !basecols.containsAttribute(ncolumn)) {
               ncolumn = (ColumnRef) ncolumn.clone();
               ncolumn.setVisible(dvisible);

               if(def) {
                  ncolumn.setAlias(null);
               }

               basecols.setAttribute(i, ncolumn);
            }
            else {
               basecols.removeAttribute(i);
            }
         }
         else if(!column.isExpression()) {
            ColumnRef ncolumn = (ColumnRef) defcols.getAttribute(nidx);

            // should use the base column type if this column is not expression,
            // otherwise a string column may be mistakenly changed to double. (56149)
            //if(!def || !XSchema.STRING.equals(ncolumn.getDataType())) {
            column.setDataType(ncolumn.getDataType());
            //}
         }
         else {
            if(check) {
               List<AttributeRef> containedAttributes = getContainedAttributes(column, false);

               if(containedAttributes.size() > 0) {
                  for(AttributeRef attr : containedAttributes) {
                     if(!defcols.containsAttribute(attr)) {
                        column.setValid(false);
                        break;
                     }
                  }
               }

               if(!isValidDateRange(column, defcols, aggregateInfo, mv)) {
                  basecols.removeAttribute(i);
               }
            }

            final ColumnRef ecolumn = column;
            ExpressionRef attr = (ExpressionRef) column.getDataRef();

            if(attr.isExpressionEditable() && !column.isSQL()) {
               String exp = attr.getExpression();

               ScriptIterator iterator = new ScriptIterator(exp);
               ScriptListener listener = (token, pref, cref) -> {
                  if(token.isRef() && !PARAMETER.equals(token.val)
                     && !FIELD2.equals(token.val) &&
                     (pref == null || !FIELD2.equals(pref.val)))
                  {
                     if(!token.val.matches("[0-9]+$")) {
                        Assembly assembly = box.getWorksheet().getAssembly(token.val);

                        if(check && assembly == null) {
                           ecolumn.setValid(false);
                        }
                     }
                  }
               };

               iterator.addScriptListener(listener);
               iterator.iterate();
            }
         }
      }

      // add new columns
      for(int i = 0; i < defcols.getAttributeCount(); i++) {
         ColumnRef ncolumn = (ColumnRef) defcols.getAttribute(i);

         if(!basecols.containsAttribute(ncolumn)) {
            ncolumn = (ColumnRef) ncolumn.clone();
            ncolumn.setVisible(dvisible);

            if(def) {
               ncolumn.setAlias(null);
            }

            // Bug #61431, maintain the index of the columns for a concatenated table
            if(getTable() instanceof ConcatenatedTableAssembly) {
               basecols.addAttribute(i, ncolumn, false);
            }
            else {
               basecols.addAttribute(ncolumn, false);
            }
         }
      }

      // for 10.1 bc
      // @see WS10_1Transformer.processGroupRef
      // don't fix embedded table header, import data should be as is
      boolean bc = "true".equalsIgnoreCase(getTable().getProperty("BC_VALIDATE"));

      if(fixingAlias && !(getTable() instanceof EmbeddedTableAssembly && !bc) &&
         (box.isFixingAlias() || bc) && MVTransformer.findMVTable(getTable()) == null)
      {
         AssetUtil.fixAlias(basecols);
      }
   }

   protected boolean isValidDateRange(ColumnRef column, ColumnSelection ncolumns,
                                      AggregateInfo aggregateInfo, boolean mv)
   {
      return true;
   }

   protected boolean columnSelectionContainsRef(DataRef ref, ColumnSelection defcols) {
      if(defcols.containsAttribute(ref)) {
         return true;
      }

      if(ref instanceof ExpressionRef) {
         Enumeration attributes = ref.getAttributes();

         while(attributes.hasMoreElements()) {
            Object attr = attributes.nextElement();

            if(!(attr instanceof DataRef)) {
               continue;
            }

            if(defcols.containsAttribute((DataRef) attr)) {
               return true;
            }
         }
      }

      return false;
   }

   /**
    * Verify that the column selection is valid.
    */
   protected boolean validColSel(ColumnSelection cols) {
      return cols != null && !(cols instanceof NullColumnSelection) && cols.getAttributeCount() > 0;
   }

   /**
    * Validate the ranking.
    * @param conds the specified ranking.
    */
   protected void validateRanking(ConditionList conds) {
      HierarchyListModel model = new HierarchyListModel(conds);
      ColumnSelection columns = getTable().getColumnSelection();

      for(int i = model.getSize() - 1; i >= 0; i--) {
         if(i >= model.getSize()) {
            continue;
         }

         if(model.isConditionItem(i)) {
            ConditionItem item = (ConditionItem) model.getElementAt(i);
            DataRef attr = item.getAttribute();

            if(!columns.containsAttribute(attr)) {
               model.removeConditionItem(i);
               LOG.warn("Column not found, removing ranking condition: {}", attr);
               continue;
            }

            RankingCondition rcond = (RankingCondition) item.getXCondition();

            if(!rcond.isValid(columns)) {
               model.removeConditionItem(i);
               LOG.warn("Aggregate not found, removing ranking condition: {}",
                        rcond.getDataRef());
            }
         }
      }
   }

   /**
    * Check if a column is hidden by vpm in a physical table or logical model that the table
    * reads. These columns are left out of the default column selection.
    */
   private boolean isVpmHiddenSourceColumn(TableAssembly table, DataRef column) {
      Principal user = box.getUser();

      if(!box.isVPMEnabled() || user instanceof XPrincipal principal &&
         "true".equals(principal.getProperty("bypassVPM")))
      {
         return false;
      }

      if(table instanceof ComposedTableAssembly composed) {
         for(TableAssembly child : composed.getTableAssemblies(false)) {
            if(child != null && isVpmHiddenSourceColumn(child, getChildColumn(child, column))) {
               return true;
            }
         }

         return false;
      }

      if(!(table instanceof BoundTableAssembly bound) || bound.getSourceInfo() == null) {
         return false;
      }

      SourceInfo source = bound.getSourceInfo();

      try {
         if(source.getType() == SourceInfo.MODEL) {
            return isVpmHiddenAttribute(source, column, user);
         }

         if(source.getType() == SourceInfo.PHYSICAL_TABLE) {
            String name = source.getSource();

            return VpmProcessor.getInstance().getHiddenColumnsSelector(
               new String[] { name }, new String[] { name + "." + column.getAttribute() },
               source.getPrefix(), null, box.getVariableTable(), user)
               .apply(name, column.getAttribute());
         }

         return false;
      }
      catch(RuntimeException ex) {
         throw ex;
      }
      catch(Exception ex) {
         throw new MessageException(ex);
      }
   }

   /**
    * Map a column of a composed table to the column of one of its sub tables.
    */
   private static DataRef getChildColumn(TableAssembly child, DataRef column) {
      ColumnSelection columns = child.getColumnSelection(false);

      for(int i = 0; i < columns.getAttributeCount(); i++) {
         ColumnRef ref = (ColumnRef) columns.getAttribute(i);
         String name = ref.getAlias() != null ? ref.getAlias() : ref.getAttribute();

         if(name.equals(column.getAttribute())) {
            return ref;
         }
      }

      // the column is no longer in the sub table, only its name is known
      return new AttributeRef(null, column.getAttribute());
   }

   /**
    * Check if vpm hides an attribute of a logical model. The attribute is matched by entity
    * and name, or by name only if the entity of the column is not an entity of the model.
    */
   private boolean isVpmHiddenAttribute(SourceInfo source, DataRef column, Principal user)
      throws Exception
   {
      XAttribute[] all = XUtil.getAttributes(
         source.getPrefix(), source.getSource(), null, user, false, false);
      XAttribute[] visible = XUtil.getAttributes(
         source.getPrefix(), source.getSource(), null, user, false, true, box.getVariableTable());
      Set<String> visibleNames = Arrays.stream(visible)
         .map(a -> a.getEntity() + "." + a.getName())
         .collect(Collectors.toSet());
      boolean hasEntity = Arrays.stream(all)
         .anyMatch(a -> a.getEntity().equals(column.getEntity()));

      return Arrays.stream(all)
         .filter(a -> !hasEntity || a.getEntity().equals(column.getEntity()))
         .filter(a -> a.getName().equals(column.getAttribute()))
         .anyMatch(a -> !visibleNames.contains(a.getEntity() + "." + a.getName()));
   }

   /**
    * Validate the condition list.
    * @param conds the specified condition list.
    * @param post <tt>true</tt> to treat as a post condition list,
    */
   protected final void validateConditionList(ConditionList conds, boolean post) {
      if(conds == null) {
         return;
      }

      // condition pushed down in ws selection down transformer, don't modify it
      // otherwise the condition may be lost or columns won't match
      if("true".equals(getTable().getProperty("selection.down"))) {
         return;
      }

      // condition will apply to the child, some column in child (e.g. calc field) may
      // not be in the parent. those columns will be removed in the validation.
      if(MVTool.isMVConditionParent(getTable())) {
         return;
      }

      HierarchyListModel model = new HierarchyListModel(conds);
      AggregateInfo aggregateInfo = getAggregateInfo();

      if(getPostAggregateInfo() != null) {
         aggregateInfo = getPostAggregateInfo();
      }

      ColumnSelection columns = getTable().getColumnSelection();
      int min = Integer.MAX_VALUE;

      for(int i = 0; i < conds.getSize(); i++) {
         min = Math.min(min, conds.getItem(i).getLevel());
      }

      for(int i = 0; min > 0 && i < conds.getSize(); i++) {
         HierarchyItem item = conds.getItem(i);
         item.setLevel(item.getLevel() - min);
      }

      // for crosstab or rotated table, we do not validate the condition list
      if(aggregateInfo.isCrosstab() || (getTable() instanceof RotatedTableAssembly)) {
         return;
      }

      for(int i = model.getSize() - 1; i >= 0; i--) {
         if(i >= model.getSize()) {
            continue;
         }

         if(!model.isConditionItem(i)) {
            continue;
         }

         ConditionItem item = (ConditionItem) model.getElementAt(i);
         DataRef attr = item.getAttribute();

         // @by larryl, the runtime condition field and the column list may
         // or may not contain the table name as the entity. If we are to
         // remove this logic, we need to check all places and different
         // data sources to make sure the field and the column list are
         // consistent
         // don't silently drop a condition (or move it to another column of the same name)
         // if its column is gone from the selection because a vpm hides it
         // the column of an aggregate in a post condition is the aggregated column
         DataRef source = attr instanceof AggregateRef aggregate &&
            !(attr instanceof CompositeAggregateRef) ? aggregate.getDataRef() : attr;

         if(source != null && !(source instanceof CompositeAggregateRef) &&
            !(source instanceof CalculateRef) && !columns.containsAttribute(source) &&
            (source.getEntity() != null ||
               columns.getAttribute(source.getAttribute(), true) == null) &&
            isVpmHiddenSourceColumn(getTable(), source))
         {
            throw new HiddenColumnConditionException(source);
         }

         if(!columns.containsAttribute(attr)) {
            DataRef attr2 = columns.getAttribute(attr.getAttribute(), true);

            if(attr2 != null) {
               item.setAttribute(attr = attr2);
            }
         }

         if(attr == null || columns.findAttribute(attr) == null &&
            !(attr instanceof CompositeAggregateRef) && !(attr instanceof CalculateRef))
         {
            model.removeConditionItem(i);
            continue;
         }

         if(attr instanceof AggregateRef) {
            AggregateRef[] aggregates = aggregateInfo.getAggregates();
            boolean contained = false;

            for(int j = 0; j < aggregates.length; j++) {
               if(aggregates[j].equalsAggregate(attr)) {
                  contained = true;
                  break;
               }
            }

            if(!contained) {
               model.removeConditionItem(i);
               continue;
            }
         }
         // post condition list? check whether we should replace
         // the original data ref with its corrresponding aggregate
         else if(post) {
            AggregateRef aggregate = aggregateInfo.getAggregate(attr);

            if(aggregate != null) {
               item.setAttribute(aggregate);
            }
         }

         XCondition xcond = item.getXCondition();

         if(xcond instanceof AssetCondition) {
            AssetCondition acond = (AssetCondition) xcond;
            SubQueryValue sub = acond.getSubQueryValue();

            if(sub != null) {
               TableAssembly subTable = sub.getTable();

               if(subTable == null) {
                  model.removeConditionItem(i);
                  continue;
               }

               ColumnSelection scolumns = subTable.getColumnSelection(true);

               try {
                  if(!sub.checkValidity(scolumns, columns)) {
                     model.removeConditionItem(i);
                  }
               }
               catch(Exception ex) {
                  LOG.warn("Failed to check validity of column " +
                     "selections, removing sub-query condition", ex);
                  model.removeConditionItem(i);
                  continue;
               }
            }
         }
      }
   }

   /**
    * Get the string representation of a column.
    * @param column the specified column.
    * @return the string representation of the column.
    */
   protected final String getColumn(DataRef column) {
      DataRef base = getBaseAttribute(column);

      if(base.isExpression()) {
         return getExpressionColumn((ExpressionRef) base, format, true);
      }

      String col = getAttributeColumn((AttributeRef) base);
      UniformSQL nsql = getUniformSQL();

      if(nsql != null && col != null) {
         JDBCSelection selection2 = (JDBCSelection) nsql.getBackupSelection();
         ColumnRef cref = findColumn(column);
         String alias = getAlias(cref);
         alias = Tool.equals(col, alias) ? null : alias;
         boolean found = false;

         for(int i = 0; i < selection2.getColumnCount(); i++) {
            String col2 = selection2.getColumn(i);
            String alias2 = selection2.getAlias(i);

            if(col2.equals(col) && Tool.equals(alias, alias2)) {
               found = true;
               break;
            }
         }

         if(!found) {
            int index = selection2.addColumn(col);
            selection2.setExpression(index, column.isExpression() || column.isQueryExpressionField());

            if(alias != null) {
               selection2.setAlias(index, alias);
            }

            if(!column.isExpression() && isQualifiedName(col)) {
               String tname = getMergedTableName(cref);

               if(tname != null) {
                  selection2.setTable(col, tname);
               }
            }
         }
      }

      return col;
   }

   /**
    * Get the select column of the query before the merge, written as a quoted identifier
    * (o."Mixed", "Order Date"), that a column is merged from. The parser stores the column
    * without its quotes and records the quoting by position, so the merge, which rebuilds the
    * select list, group by, order by and conditions from the stored text, has to carry the
    * record (Bug #77786).
    * The column is found by its exact name, as written: getAttributeColumn ignores case, so
    * with o."Mixed" and o.mixed both selected it may give the path of the other column.
    * @param column the specified column.
    * @param col the merged column text, from getColumn.
    * @return the index in the backup selection, or -1 if the column was not written as a
    *         quoted identifier, or is not found by its exact name.
    */
   private int getQuotedSourceIndex(DataRef column, String col) {
      UniformSQL nsql = getUniformSQL();

      if(column == null || col == null || nsql == null ||
         !(nsql.getBackupSelection() instanceof JDBCSelection bselection))
      {
         return -1;
      }

      DataRef base = getBaseAttribute(column);

      if(base == null || base.isExpression()) {
         return -1;
      }

      int idx = indexOfExactColumn(bselection, getAttributeString(base));
      return idx >= 0 && col.equals(bselection.getColumn(idx)) &&
         !bselection.isExpression(idx) && bselection.isQuoted(idx) ? idx : -1;
   }

   /**
    * Check if a column is merged from an unquoted niladic keyword function (current_date,
    * user...) in the select list of the query before the merge. The parser marks such a select
    * item as an expression, but the worksheet column only carries the mark when the query
    * dialog built it (queryExpressionField), so an imported or older worksheet would merge it
    * as a column and the keyword would be quoted as an identifier (Bug #78489).
    * The column is found as in getQuotedSourceIndex. A keyword written as a quoted identifier
    * ("current_date") is not an expression in the backup selection, so it stays a column.
    * @param column the specified column.
    * @param col the merged column text, from getColumn.
    * @return true if the source select item is an unquoted niladic keyword function.
    */
   private boolean isNiladicKeywordSource(DataRef column, String col) {
      UniformSQL nsql = getUniformSQL();

      if(column == null || column.isExpression() || !XUtil.isNiladicKeywordFunction(col) ||
         nsql == null || nsql.getBackupSelection() == null)
      {
         return false;
      }

      DataRef base = getBaseAttribute(column);

      if(base == null || base.isExpression()) {
         return false;
      }

      XSelection bselection = nsql.getBackupSelection();
      int idx = indexOfExactColumn(bselection, getAttributeString(base));
      return idx >= 0 && col.equals(bselection.getColumn(idx)) && bselection.isExpression(idx);
   }

   /**
    * Find a column by its path, alias or column segment, as XSelection.indexOfColumn does,
    * comparing case.
    */
   private static int indexOfExactColumn(XSelection selection, String name) {
      if(name == null) {
         return -1;
      }

      for(int i = 0; i < selection.getColumnCount(); i++) {
         if(name.equals(selection.getColumn(i))) {
            return i;
         }
      }

      for(int i = 0; i < selection.getColumnCount(); i++) {
         if(name.equals(selection.getAlias(i))) {
            return i;
         }
      }

      for(int i = 0; i < selection.getColumnCount(); i++) {
         String path = selection.getColumn(i);

         if(selection.getAlias(i) == null && path != null && path.endsWith("." + name)) {
            return i;
         }
      }

      return -1;
   }

   /**
    * Get the column segment, as written, of the quoted select column at an index of the
    * backup selection (Mixed for o."Mixed"), or <tt>null</tt> for a bare quoted identifier.
    */
   private String getQuotedSourceSegment(int bidx) {
      return ((JDBCSelection) getUniformSQL().getBackupSelection()).getQuotedColumn(bidx);
   }

   /**
    * Restore the quotes of a column written as a quoted identifier in the text of a column
    * used inside an expression (e.g. an aggregate), as the parser keeps it in the text of an
    * expression (o."Mixed"). A part already quoted is left as it is.
    * @param path the stored column, without its quotes.
    * @param str the text generated for the column.
    * @param segment the column segment as written, or <tt>null</tt> for a bare identifier.
    */
   private String quoteSourceColumn(String path, String str, String segment) {
      String q = getSQLHelper(getUniformSQL()).getQuote();
      boolean qualified = segment != null && path.endsWith("." + segment);
      String column = qualified ? segment : path;
      // escape an embedded quote char by doubling it (#77661)
      String quoted = q + column.replace(q, q + q) + q;

      if(str.equals(column)) {
         return quoted;
      }
      else if(qualified && str.endsWith("." + column)) {
         return str.substring(0, str.length() - column.length()) + quoted;
      }

      // already quoted
      return str;
   }

   /**
    * Get the string representation of an expression column.
    * @param column the specified expression column.
    * @param format the specified atttribute format.
    * @return the string representation of the expression column.
    */
   protected final String getExpressionColumn(ExpressionRef column,
                                              AttributeFormat format,
                                              boolean quote)
   {
      return getExpressionColumn(column, format, quote, true);
   }

   private String getExpressionColumn(ExpressionRef column, AttributeFormat format, boolean quote,
                                      boolean warnOnNull)
   {
      if(!columnVisiting.add(column)) {
         LOG.warn("Circular reference in expression column [" + getTable().getName() + ":" +
                  column.toView() + "]: " + column.getExpression());
         return null;
      }

      try {
         return getExpressionColumn0(column, format, quote, warnOnNull);
      }
      finally {
         columnVisiting.remove(column);
      }
   }

   private String getExpressionColumn0(ExpressionRef column, AttributeFormat format,
                                       boolean quote, boolean warnOnNull)
   {
      boolean aliased = column instanceof AliasDataRef;
      ColumnSelection cols = getTable().getColumnSelection();
      UniformSQL sql = getUniformSQL();
      SQLHelper helper = getSQLHelper(sql);

      if(column instanceof SQLExpressionRef) {
         SQLExpressionRef sexp = (SQLExpressionRef) column;

         if(sql != null) {
            sexp.setDBType(helper.getSQLHelperType());
            sexp.setDBVersion(helper.getProductVersion());
         }
      }

      String exp = ExpressionRef.getSQLExpression(true, column.getExpression());

      if(helper != null) {
         exp = helper.fixSQLExpression(exp);
      }

      StringBuilder expstr = new StringBuilder();
      int start;
      int end;

      while((start = exp.indexOf("field['")) != -1) {
         end = exp.length() <= start + 7 ? -1 : exp.indexOf("']", start + 7);

         if(end == -1) {
            break;
         }

         if(start + 7 > end) {
            break;
         }

         String name = exp.substring(start + 7, end);
         expstr.append(exp, 0, start);
         int index = name.lastIndexOf('.');
         int columnLength = -1;

         if(cols.getAttribute(name) != null && cols.getAttribute(name).getEntity() == null &&
            cols.getAttribute(name).getAttribute().contains("."))
         {
            index = -1;
            columnLength = name.length();
         }

         String entity = index == -1 ? null : name.substring(0, index);
         String attr = index == -1 ? name : name.substring(index + 1);
         // the column name as the column has it, it may have dots
         DataRef whole = cols.getAttribute(name);
         String rawAttr = whole != null && whole.getEntity() != null ? whole.getAttribute() : attr;
         AttributeRef attribute = new AttributeRef(entity, attr);

         name = format instanceof AttributeFormat2 ?
            ((AttributeFormat2) format).format(attribute, column) :
            format.format(attribute);

         if(columnLength > 0) {
            String table = name.substring(0, name.length() - columnLength - 1);
            String col = name.substring(name.length() - columnLength);
            // escape an embedded quote char by doubling it (Bug #82574)
            name = table + "." + helper.getQuote() +
               col.replace(helper.getQuote(), helper.getQuote() + helper.getQuote()) +
               helper.getQuote();
         }

         if(name == null) {
            if(entity != null) {
               attribute = new AttributeRef(null, entity + "." + attr);
               name = format instanceof AttributeFormat2 ?
                  ((AttributeFormat2) format).format(attribute, column) :
                  format.format(attribute);
            }

            if(name == null) {
               if(aliased) {
                  name = ((AliasDataRef) column).getDataRef().getName();
               }
               else {
                  if(warnOnNull) {
                     LOG.warn(
                        "Failed to get expression column [" + this.getTable().getName() + ":" +
                           column.toView() + "], attribute not found: " + attribute + " in " +
                           column.getExpression());
                  }

                  return null;
               }
            }
         }

         // sub query? not allowed
         if(isSubQuery(name)) {
            return null;
         }
         // an expression? bracket it
         else if(quote) {
            if(!isQualifiedName(name)) {
               expstr.append('(');
               expstr.append(name);
               expstr.append(')');
            }
            else {
               name = !name.contains("\"") ? quoteColumn(name) :
                  quoteUnquotedColumnPath(name, rawAttr);
               expstr.append(name);
            }
         }

         exp = exp.substring(end + 2);
      }

      expstr.append(exp);
      return expandWindowFrameTokens(expstr.toString(), helper);
   }

   /**
    * Prefix of the canonical window-frame date-interval token emitted by
    * {@code WindowExpressionRef.frameOffsetSql} for a date-valued RANGE frame offset, e.g.
    * {@code __WINFRAME_INTERVAL(7,day)}. Mirrors the {@code field['} token convention: a
    * database-agnostic placeholder embedded in the expression text that this rewrite pass expands
    * into the dialect's real SQL syntax. The {@code __} prefix namespaces the token so it
    * can never collide with user-authored {@code sql:true} expression-column text, which shares
    * this same string namespace (unlike {@code field['..']}, whose bracket syntax a user could
    * not accidentally type as literal SQL).
    */
   private static final String WINFRAME_INTERVAL_TOKEN = "__WINFRAME_INTERVAL(";

   /**
    * Expand every {@code __WINFRAME_INTERVAL(<n>,<unit>)} token in {@code exp} into the given
    * dialect's {@code INTERVAL} literal via {@link SQLHelper#formatWindowFrameInterval}. Mirrors
    * the {@code field['..']} rewrite loop above: a simple, well-bounded left-to-right scan that
    * leaves everything else in the expression untouched.
    * <p>
    * This token is only ever produced internally (by {@code WindowExpressionRef.frameOffsetSql})
    * with validated {@code (offset, unit)} inputs, so a malformed occurrence here -- missing the
    * closing {@code )}, missing the {@code ,} separator, or a non-integer offset -- signals a
    * producer bug, not bad user input. Rather than silently leaving the raw token in the emitted
    * SQL (which would surface as an opaque database syntax error), this fails loud with a named
    * {@link RuntimeException} identifying the offending token substring.
    * <p>
    * {@code helper} may be {@code null} (no resolvable dialect, e.g. no backing SQL) — the base
    * {@link SQLHelper} (ANSI/Postgres-literal default) is used in that case, matching the fallback
    * already used elsewhere in this class when no dialect-specific helper is available.
    *
    * @param exp the expression text, possibly containing zero or more window-frame interval tokens.
    * @param helper the dialect's {@code SQLHelper}, or {@code null} to use the ANSI default.
    * @return {@code exp} with every token replaced by its dialect-rendered literal; unchanged
    *         (same content) if no token is present.
    */
   static String expandWindowFrameTokens(String exp, SQLHelper helper) {
      if(exp == null || !exp.contains(WINFRAME_INTERVAL_TOKEN)) {
         return exp;
      }

      SQLHelper dialect = helper == null ? new SQLHelper() : helper;
      StringBuilder result = new StringBuilder();
      int start;

      while((start = exp.indexOf(WINFRAME_INTERVAL_TOKEN)) != -1) {
         int end = exp.indexOf(")", start + WINFRAME_INTERVAL_TOKEN.length());

         if(end == -1) {
            throw new RuntimeException(
               "malformed window-frame interval token: " + exp.substring(start));
         }

         String args = exp.substring(start + WINFRAME_INTERVAL_TOKEN.length(), end);
         int comma = args.indexOf(',');

         if(comma == -1) {
            throw new RuntimeException(
               "malformed window-frame interval token: " + exp.substring(start, end + 1));
         }

         result.append(exp, 0, start);

         int offset;

         try {
            offset = Integer.parseInt(args.substring(0, comma).trim());
         }
         catch(NumberFormatException e) {
            throw new RuntimeException(
               "malformed window-frame interval token: " + exp.substring(start, end + 1), e);
         }

         String unit = args.substring(comma + 1).trim();
         result.append(dialect.formatWindowFrameInterval(offset, unit));

         exp = exp.substring(end + 1);
      }

      result.append(exp);
      return result.toString();
   }

   /**
    * Quote the column path of an expression's field when the column name has the quote char.
    * The text already quoted is kept, as it is. A name ends with the column as it is when the
    * quote char is part of the column name ({@code SQL Query1.v Say "hi"}): a quoted text
    * is always longer than the name it quotes, so it can't end with it.
    * @param path the text the format gave for the field.
    * @param attr the column name of the field, without the table.
    * @return the path with the table and the column quoted, the quote char of the column
    * doubled, or the path if it is quoted already (Bug #82574).
    */
   private String quoteUnquotedColumnPath(String path, String attr) {
      int tlen = path.length() - attr.length();

      if(attr.isEmpty() || tlen < 0 || !path.endsWith(attr) || tlen == 1 ||
         tlen > 1 && path.charAt(tlen - 1) != '.')
      {
         return path;
      }

      String q = getSQLHelper(getUniformSQL()).getQuote();

      if(q == null || q.length() != 1 || !attr.contains(q)) {
         return path;
      }

      String column = q + attr.replace(q, q + q) + q;
      return tlen == 0 ? column :
         XUtil.quoteAlias(path.substring(0, tlen - 1), getSQLHelper(getUniformSQL())) + "." +
            column;
   }

   /**
    * Convert a string reference to a column to the DataRef. The string could be
    * partial name or alias.
    * @param attr the field referenced in the expression.
    * @param src the expression data ref to be converted.
    * @return the converted attribute.
    */
   protected DataRef convertAttributeInExpression(DataRef attr, DataRef src) {
      Tuple key = Tuple.createIdentityTuple(attr, src);
      Object rc = exprAttrs.get(key);

      // optimization
      if(rc != null) {
         return rc instanceof DataRef ? (DataRef) rc : null;
      }

      DataRef ref = convertAttributeInExpression0(attr, src);
      exprAttrs.put(key, ref != null ? ref : "");
      return ref;
   }

   private DataRef convertAttributeInExpression0(DataRef attr, DataRef src) {
      ColumnSelection columns = getTable().getColumnSelection();

      // @by larryl, the following match sequence seems a little reversed from
      // the logical order. The idea is that the logic matches what a user sees
      // on the GUI as much as possible. If an alias is defined, the alias is
      // used as the column header and it is the most likely (logical) name to
      // be used by a user. If alias is not defined, the attribute part is used
      // and will be seen by users as column header. Fully qualified name is
      // nevery displayed as column header, though it's most precise. For
      // example, if two columns Query1.quantity and Query2.quantity both
      // exists in a join table, the column headers will be quantity and
      // quantity_1. If they are used in expression, we find quantity_1 first
      // base on alias. Finding quantity is a little trickier. If we check
      // for fully qualified name, it will match either Query1 or Query2,
      // depending on the order (random). The middle loop eliminates that
      // problem.

      // check for alias first since the aliases are guaranteed to be
      // unique while the column ref may not be
      int size = columns.getAttributeCount();
      List<DataRef> refs = columns.stream().collect(Collectors.toList());

      for(DataRef ref : refs) {
         ColumnRef column = (ColumnRef) ref;

         if(attr.getName().equals(column.getAlias())) {
            if(column.getDataRef() != src) {
               return column.getDataRef();
            }
         }
      }

      // second we check for column header match where alias is not defined
      for(DataRef ref : refs) {
         ColumnRef column = (ColumnRef) ref;

         if(attr.getEntity() == null && column.getAlias() == null &&
            attr.getAttribute().equals(column.getAttribute()))
         {
            if(column.getDataRef() != src) {
               return column.getDataRef();
            }
         }
      }

      // next we check for fully qualified name
      for(DataRef ref : refs) {
         ColumnRef column = (ColumnRef) ref;

         if(column.equals(attr)) {
            if(column.getDataRef() != src) {
               return column.getDataRef();
            }
         }
         else if(attr.getEntity() == null &&
            attr.getAttribute().equals(column.getAttribute()))
         {
            if(column.getDataRef() != src) {
               return column.getDataRef();
            }
         }
         // a.b -> null."a.b"
         else if(column.getEntity() == null &&
            column.getName().equals(attr.getName()))
         {
            if(column.getDataRef() != src) {
               return column.getDataRef();
            }
         }
         // a.b -> table_O.a.b
         else if(attr.getName().equals(column.getAttribute())) {
            if(column.getDataRef() != src) {
               return column.getDataRef();
            }
         }
      }

      // check alias by ignoring case
      for(int i = 0; i < size; i++) {
         ColumnRef column = (ColumnRef) columns.getAttribute(i);

         if(attr.getName().equalsIgnoreCase(column.getAlias())) {
            if(column.getDataRef() != src) {
               return column.getDataRef();
            }
         }
      }

      // check attribute by ignoring case
      for(DataRef ref : refs) {
         ColumnRef column = (ColumnRef) ref;

         if(attr.getEntity() == null && column.getAlias() == null &&
            attr.getAttribute().equalsIgnoreCase(column.getAttribute()))
         {
            if(column.getDataRef() != src) {
               return column.getDataRef();
            }
         }
      }

      // check attribute by ignoring case and ignoring outer entity. Embedded
      // ws's table assembly is renamed so the entity would not match
      for(DataRef ref : refs) {
         ColumnRef column = (ColumnRef) ref;
         String entity = column.getEntity();

         if(entity != null && entity.startsWith("OUTER") &&
            attr.getAttribute().equalsIgnoreCase(column.getAttribute()))
         {
            if(column.getDataRef() != src) {
               return column.getDataRef();
            }
         }
      }

      return null;
   }

   /**
    * Split column to table/column pair.
    */
   protected final String[] splitColumn(String name) {
      int index = name == null ? -1 : name.lastIndexOf('.');
      int idx2 = name == null ? -1 : name.indexOf('.');

      if(index < 0) {
         return null;
      }

      ColumnSelection cols = getTable().getColumnSelection();
      String entity = name.substring(0, index);
      String attr = name.substring(index + 1);
      AttributeRef attribute = new AttributeRef(entity, attr);

      if(!containsAttribute(cols, attribute) && idx2 >= 0 && idx2 != index) {
         String entity2 = name.substring(0, idx2);
         String attr2 = name.substring(idx2 + 1);
         AttributeRef attribute2 = new AttributeRef(entity2, attr2);

         if(containsAttribute(cols, attribute2)) {
            attribute = attribute2;
         }
      }

      return new String[] {attribute.getEntity(), attribute.getAttribute()};
   }

   /**
    * Check if the specified contains attribute.
    */
   private boolean containsAttribute(ColumnSelection cols, AttributeRef attr) {
      for(int i = 0; i < cols.getAttributeCount(); i++) {
         ColumnRef column = (ColumnRef) cols.getAttribute(i);
         DataRef ref = column.getDataRef();

         if(Tool.equals(ref.getEntity(), attr.getEntity()) &&
            Tool.equals(ref.getAttribute(), attr.getAttribute()))
         {
            return true;
         }
      }

      return false;
   }

   /**
    * Quote a column.
    * @param column the specified column.
    * @return the quoted column.
    */
   protected String quoteColumn(String column) {
      SQLHelper helper = getSQLHelper(getUniformSQL());
      int idx = column.lastIndexOf('.');

      if(idx > 0) {
         String table = column.substring(0, idx);
         String col = column.substring(idx + 1);
         table = XUtil.quoteAlias(table, helper);
         col = XUtil.quoteNameSegment(col, helper);
         return table + "." + col;
      }

      return XUtil.quoteName(column, helper);
   }

   /**
    * Check if the query is fully mergeable.
    * @param sub true if is a sub query.
    * @return <tt>true</tt> if fully mergeable, <tt>false</tt> otherwise.
    */
   public boolean isQueryMergeable(boolean sub) throws Exception {
      if(!merged) {
         mergeable = isQueryMergeable0(sub);
         merged = true;
      }

      return mergeable;
   }

   /**
    * Check if the query would be fully mergeable if its memory only conditions (e.g. the
    * range of a string range slider, bug #82975) were not there. The result is not cached.
    * Bug #84130.
    * @param sub true if is a sub query.
    */
   boolean isQueryMergeableExceptMemoryOnly(boolean sub) throws Exception {
      ignoreMemoryOnly = true;

      try {
         return isQueryMergeable0(sub);
      }
      finally {
         ignoreMemoryOnly = false;
      }
   }

   /**
    * Check if conditions of a mirror above this query can be added to the pre conditions of
    * this query (see {@link #absorbConditions}), or of a query below it, so that they are
    * applied by the database while the memory only conditions stay in memory. Only the
    * queries that merge their where clause by group (see {@link #mergeWhere}) can.
    * Bug #84130.
    * @param conds the conditions on the columns of this query.
    */
   boolean canAbsorbConditions(ConditionList conds) throws Exception {
      return false;
   }

   /**
    * Check if this query, which can be merged into SQL only if its memory only conditions
    * are not counted, can add conditions to its where clause. It must not change the rows
    * the conditions are applied to, and the database must be able to apply every condition.
    * Bug #84130.
    * @param conds the conditions on the columns of this query.
    */
   final boolean canAbsorbConditionsInWhere(ConditionList conds) throws Exception {
      return !isQueryMergeable(true) && isQueryMergeableExceptMemoryOnly(true) &&
         isWhereFoldable() && isConditionListFoldable(conds);
   }

   /**
    * Check if a where condition added to this query is applied to the same rows as a
    * condition applied on the result of the query, i.e. the query has no aggregate, post
    * condition, ranking, distinct or max rows. Bug #84130.
    */
   boolean isWhereFoldable() throws Exception {
      TableAssembly table = getTable();
      ConditionListWrapper post = getPostConditionList();
      ConditionList postList = post == null ? null : post.getConditionList();

      return !table.isAggregate() && table.getAggregateInfo().isEmpty() &&
         (getPostAggregateInfo() == null || getPostAggregateInfo().isEmpty()) &&
         (postList == null || postList.isEmpty()) && getRankingConditionList().isEmpty() &&
         !table.isDistinct() && table.getMaxRows() <= 0 && table.getMaxDisplayRows() <= 0;
   }

   /**
    * Check if every condition of a list can be merged into the where clause of the query
    * on its own, the way {@link #mergeWhere} decides for each group. Bug #84130.
    * @param conds the conditions on the columns of this query.
    */
   boolean isConditionListFoldable(ConditionList conds) throws Exception {
      if(conds.isEmpty()) {
         return true;
      }

      SQLHelper sqlHelper = getSQLHelper(getUniformSQL());

      for(int i = 0; i < conds.getSize(); i += 2) {
         if(!isConditionItemMergeable(conds.getConditionItem(i), sqlHelper)) {
            return false;
         }
      }

      return true;
   }

   /**
    * Add conditions of a mirror of this query to the pre conditions of this query, as one
    * group joined with AND, so that mergeWhere pushes the mergeable groups to the database
    * even when other groups of the list can only be applied in memory. Bug #84130.
    * @param conds the conditions on the columns of this query, not changed.
    */
   void absorbConditions(ConditionList conds) throws Exception {
      foldPreConditions(conds);
   }

   /**
    * Remember conditions that were added to this query (not to its table assembly), so the data
    * cache key of the query differs from the key of the query without them: the data of the
    * same table assembly, cached unfiltered, must not be served for it. Bug #84130.
    */
   final void addAbsorbedKey(ConditionList conds) {
      String key = getConditionKey(conds);
      absorbedKey = absorbedKey == null ? key : absorbedKey + " && " + key;
   }

   final String getAbsorbedKey() {
      return absorbedKey;
   }

   /**
    * A key of the full content of a condition list: the attribute, operation, negation and every
    * value of each condition, the junctions and the levels. Not the display string, which cuts
    * long value lists and depends on the locale.
    */
   static String getConditionKey(ConditionList conds) {
      StringBuilder sb = new StringBuilder();

      for(int i = 0; i < conds.getSize(); i++) {
         HierarchyItem item = conds.getItem(i);
         sb.append('{').append(item.getLevel()).append(':');

         if(item instanceof JunctionOperator) {
            sb.append('J').append(((JunctionOperator) item).getJunction());
         }
         else if(item instanceof ConditionItem) {
            ConditionItem citem = (ConditionItem) item;
            DataRef ref = citem.getAttribute();
            appendKey(sb, ref == null ? null : ref.getName());
            XCondition xcond = citem.getXCondition();

            if(xcond instanceof Condition) {
               Condition cond = (Condition) xcond;
               appendKey(sb, cond.getType());
               sb.append(cond.getOperation()).append(cond.isNegated() ? '!' : '=')
                  .append(cond.isEqual() ? 'e' : 'n')
                  .append(cond.isStrictMatchNull() ? 's' : 'l')
                  .append(cond.isCaseSensitive() ? 'c' : 'i')
                  .append(cond.isMemoryOnly() ? 'm' : 'd').append('[');

               for(Object value : cond.getValues()) {
                  appendKey(sb, value instanceof Date ? "D" + ((Date) value).getTime() :
                            value == null ? null : value.getClass().getName() + "=" + value);
               }

               sb.append(']');
            }
            else if(xcond != null) {
               appendKey(sb, xcond.getClass().getName() + xcond);
            }
         }

         sb.append('}');
      }

      return sb.toString();
   }

   private static void appendKey(StringBuilder sb, String str) {
      sb.append(str == null ? -1 : str.length()).append(':').append(str);
   }

   private void foldPreConditions(ConditionList conds) {
      addAbsorbedKey(conds);
      List<ConditionList> list = new ArrayList<>();
      list.add(getPreConditionList().clone());
      list.add(conds.clone());
      preconds = ConditionUtil.mergeConditionList(list, JunctionOperator.AND);
   }

   /**
    * Validate the query.
    */
   protected void validate() {
      // setColumnSelection() inside validateColumnSelection() drops the group/aggregate/sort
      // inputs whose column no longer exists in the source; remember them to report the loss
      AggregateInfo aggregateInfo = getAggregateInfo();
      // the crosstab state is read first, validation may drop the aggregates it depends on
      boolean crosstab = aggregateInfo.isCrosstab() || getTable() instanceof AbstractTableAssembly &&
         ((AbstractTableAssembly) getTable()).isCrosstab();
      Set<Object> storedInputs = Collections.newSetFromMap(new IdentityHashMap<>());
      storedInputs.addAll(Arrays.asList(aggregateInfo.getGroups()));
      storedInputs.addAll(Arrays.asList(aggregateInfo.getAggregates()));
      storedInputs.addAll(Arrays.asList(getTable().getSortInfo().getSorts()));

      // validate select
      validateColumnSelection();
      ColumnSelection columns = getTable().getColumnSelection();

      // validate where
      ConditionList conds = getPreConditionList();

      // validate group by
      aggregateInfo.validate(columns);

      // validate having
      ConditionListWrapper wrapper = getPostConditionList();
      conds = wrapper.getConditionList();

      // validate order by
      SortInfo sortInfo = getTable().getSortInfo();
      sortInfo.validate(columns);
      warnDroppedInputs(storedInputs, aggregateInfo, crosstab);

      // validate ranking
      wrapper = getRankingConditionList();
      conds = wrapper.getConditionList();
      validateRanking(conds);
   }

   /**
    * Tell the user which stored group, aggregate and sort inputs validate() dropped because
    * their column no longer exists in the source table. Without this the table silently
    * loses those columns, e.g. an aggregate mirror whose upstream column was removed.
    * Only runtime worksheet queries warn; the tables a viewsheet runtime executes, vpm
    * filtered queries, crosstabs and calc/expression inputs are left alone.
    */
   private void warnDroppedInputs(Set<Object> storedInputs, AggregateInfo aggregateInfo,
                                  boolean crosstab)
   {
      if(!AssetQuerySandbox.isRuntimeMode(mode) || crosstab ||
         box.getVPMUser() != null ||
         box.getViewsheetSandbox() != null && box.getViewsheetSandbox().isRuntime())
      {
         return;
      }

      Set<Object> kept = Collections.newSetFromMap(new IdentityHashMap<>());
      kept.addAll(Arrays.asList(aggregateInfo.getGroups()));
      kept.addAll(Arrays.asList(aggregateInfo.getAggregates()));
      kept.addAll(Arrays.asList(getTable().getSortInfo().getSorts()));

      for(Object input : storedInputs) {
         if(kept.contains(input)) {
            continue;
         }

         String message = upstreamColumnLossMessage(getTable().getName(), input);

         if(message != null) {
            CoreTool.addUserWarning(message);
         }
      }
   }

   /**
    * The warning for a stored group, aggregate or sort input that was dropped because its column
    * no longer exists in the source table, or {@code null} when the input is one that is never
    * reported (composite aggregates, expression, calc and alias references). Shared with the
    * worksheet caller's refresh and preview checks so they word and filter the loss identically.
    */
   public static String upstreamColumnLossMessage(String tableName, Object input) {
      DataRef ref = input instanceof GroupRef ? ((GroupRef) input).getDataRef() :
         input instanceof AggregateRef ? ((AggregateRef) input).getDataRef() :
         input instanceof SortRef ? ((SortRef) input).getDataRef() : null;

      if(input instanceof CompositeAggregateRef || ref == null || ref.isExpression() ||
         ref instanceof CalculateRef || VSUtil.isAggregateCalc(ref) ||
         ref instanceof ColumnRef && ((ColumnRef) ref).getDataRef() instanceof AliasDataRef)
      {
         return null;
      }

      String kind = input instanceof GroupRef ? "group" :
         input instanceof AggregateRef ? "aggregate" : "sort";
      return Catalog.getCatalog().getString(
         "viewer.worksheet.upstreamColumnMissing", tableName, ref.getName(), kind);
   }

   /**
    * Check if the query is fully mergeable.
    * @param sub true if is a sub query.
    * @return <tt>true</tt> if fully mergeable, <tt>false</tt> otherwise.
    */
   private boolean isQueryMergeable0(boolean sub) throws Exception {
      // source not mergeable?
      if(!isSourceMergeable()) {
         return false;
      }

      // sql is not mergeable as a sub query?
      if(sub && !getTable().isSQLMergeable()) {
         return false;
      }

      // where not mergeable?
      if(!isPreConditionListMergeable()) {
         return false;
      }

      // group by not mergeable?
      if(!isAggregateInfoMergeable()) {
         return false;
      }

      // having not mergeable?
      if(!isPostConditionListMergeable()) {
         return false;
      }

      // order by not mergeable?
      if(!isSortInfoMergeable()) {
         return false;
      }

      // select not mergeable?
      if(!isColumnSelectionMergeable()) {
         return false;
      }

      // ranking not mergeable?
      if(!isRankingMergeable()) {
         return false;
      }

      return true;
   }

   /**
    * Check if the pre condition list is mergeable.
    * @return <tt>true</tt> if mergeable, <tt>false</tt> otherwise.
    */
   public boolean isPreConditionListMergeable() throws Exception {
      if(!isSourceMergeable()) {
         return false;
      }

      ConditionList conds = getPreConditionList();

      return isConditionListMergeable(conds);
   }

   /**
    * Check if a condition list is mergeable.
    * @param conds the specified condition list.
    * @return <tt>true</tt> if mergeable, <tt>false</tt> otherwise.
    */
   protected boolean isConditionListMergeable(ConditionList conds)
      throws Exception
   {
      if(!isSourceMergeable()) {
         return false;
      }

      SQLHelper sqlHelper = getSQLHelper(getUniformSQL());

      for(int i = 0; i < conds.getSize(); i += 2) {
         ConditionItem item = conds.getConditionItem(i);
         DataRef ref = item.getAttribute();
         ref = findColumn(ref);

         if(!isAttributeMergeable(ref)) {
            return false;
         }

         XCondition xcond = item.getXCondition();

         if(isOneOfUnsupported(xcond, sqlHelper)) {
            return false;
         }

         if((xcond instanceof DateCondition) && !(xcond instanceof DateRange)) {
            continue;
         }

         if(!(xcond instanceof Condition)) {
            return false;
         }

         Condition cond0 = (Condition) xcond;

         // Bug #82975, kept in step with isConditionItemMergeable
         if(cond0.isMemoryOnly() && !ignoreMemoryOnly) {
            return false;
         }

         // check field value
         DataRef[] refs = cond0.getDataRefValues();

         for(int j = 0; j < refs.length; j++) {
            DataRef ref2 = refs[j];

            if(ref2 != null) {
               ref2 = findColumn(ref2);

               if(!isAttributeMergeable(ref2)) {
                  return false;
               }
            }
         }

         if(!(xcond instanceof AssetCondition)) {
            continue;
         }

         AssetCondition cond = (AssetCondition) xcond;

         // check sub query value
         SubQueryValue sub = cond.getSubQueryValue();

         if(sub == null) {
            continue;
         }

         TableAssembly table = sub.getTable();
         String source1 = table.getSource();
         String source2 = getTable().getSource();

         if(source1 == null || !source1.equals(source2)) {
            return false;
         }

         table = (TableAssembly) table.clone();
         AssetQuery query = AssetQuery.createAssetQuery(
            table, fixSubQueryMode(mode), box, true, -1L, false, true);
         query.setSubQuery(true);
         query.plan = PreAssetQuery.this.plan;

         if(!query.isQueryMergeable(true)) {
            return false;
         }

         UniformSQL sql = query.getUniformSQL();
         SQLHelper helper = getSQLHelper(sql);

         if(!helper.supportsOperation(SQLHelper.CONDITION_SUBQUERY)) {
            return false;
         }

         if(isQuantifiedSubQueryCondition(cond) &&
            !helper.supportsOperation(SQLHelper.CONDITION_SUBQUERY_ANY))
         {
            return false;
         }
      }

      return true;
   }

   /**
    * Check if the group information is mergeable.
    * @return <tt>true</tt> if mergeable, <tt>false</tt> otherwise.
    */
   public boolean isAggregateInfoMergeable() throws Exception {
      if(!isSourceMergeable()) {
         return false;
      }

      // bind group by and having
      return isAggregateInfoMergeable0() && isPostConditionListMergeable0();
   }

   /**
    * Get the group info of the contained table assembly.
    * @return the group info of the contained table assembly.
    */
   public AggregateInfo getAggregateInfo() {
      if(AssetQuerySandbox.isRuntimeMode(mode)
         || AssetQuerySandbox.isEmbeddedMode(mode) || isSubQuery()
         || getTable().isAggregate()
         || getTable().getName().startsWith(Assembly.TABLE_VS))
      {
         return getTable().getAggregateInfo();
      }

      return new AggregateInfo();
   }

   /**
    * Get the AggregateInfo for post process.
    *
    * @return
    */
   protected AggregateInfo getPostAggregateInfo() {
      return null;
   }

   /**
    * Get the SortInfo for post process.
    *
    * @return
    */
   protected SortInfo getPostSortInfo() throws Exception {
      return null;
   }

   /**
    * Get the post condition list of the contained table assembly.
    * @return the post condition list of the contained table assembly.
    */
   public ConditionListWrapper getPostConditionList() {
      if(postconds == null) {
         TableAssembly table = getTable();
         boolean postConditionHasCubeMeasure =
            "true".equals(table.getProperty("Post_Condition_HasCubeMeasure"));

         // An adhoc filter on a chart aggregate (VS_ASSEMBLY source) places the aggregate
         // filter (e.g. Sum(customer_id) >= N) in the post-runtime (HAVING) slot of the
         // wrapping mirror table. The mirror itself is not aggregated (its aggregation is in
         // the inner table) and the composer preview runs in live mode, so without this check
         // the guard below would discard that HAVING and the chart would not be filtered.
         // (Bug #75326, follow-on to #75263)
         ConditionListWrapper postRtWrapper = table.getPostRuntimeConditionList();
         boolean hasPostRuntimeCondition = postRtWrapper != null &&
            postRtWrapper.getConditionList() != null && !postRtWrapper.getConditionList().isEmpty();

         if(!postConditionHasCubeMeasure && !table.isAggregate()
            && !AssetQuerySandbox.isEmbeddedMode(mode) && !isSubQuery() && ginfo.isEmpty()
            && !AssetQuerySandbox.isRuntimeMode(mode) && !hasPostRuntimeCondition)
         {
            postconds = new ConditionList();
         }
         else {
            ConditionListWrapper pwrapper = table.getPostConditionList();
            ConditionList postconds0 = pwrapper.getConditionList();

            // ignore filtering? just remove all the conditions
            if(postconds0 != null && box.isIgnoreFiltering()) {
               postconds0.removeAllItems();
            }

            ConditionListWrapper rwrapper = getTable().getPostRuntimeConditionList();
            List list = new ArrayList();
            list.add(postconds0);
            list.add(rwrapper == null ? null : rwrapper.getConditionList());
            ConditionList conds = ConditionUtil.mergeConditionList(list, JunctionOperator.AND);
            postconds = conds == null ? new ConditionList() : conds;
            validateConditionList(postconds, true);
         }
      }

      return postconds;
   }

   /**
    * Check if the aggregates contain two or more count distinct and the database cannot
    * run them in one ungrouped select (Derby).
    */
   private boolean isMultiDistinctUnsupported(AggregateRef[] aggregates) {
      int distinct = 0;

      for(AggregateRef aggregate : aggregates) {
         if(aggregate.getFormula() == AggregateFormula.COUNT_DISTINCT) {
            distinct++;
         }
      }

      if(distinct < 2) {
         return false;
      }

      SQLHelper helper = getSQLHelper(getUniformSQL());
      return helper != null && "derby".equals(helper.getSQLHelperType());
   }

   /**
    * Check if the group information is mergeable.
    * @return <tt>true</tt> if mergeable, <tt>false</tt> otherwise.
    */
   private boolean isAggregateInfoMergeable0() throws Exception {
      AggregateInfo info = getAggregateInfo();

      if(info.isCrosstab()) {
         return false;
      }

      if(info.isEmpty()) {
         return true;
      }

      // where not mergeable?
      if(!isPreConditionListMergeable()) {
         return false;
      }

      if(!isRankingGroupCompatible()) {
         return false;
      }

      ColumnSelection cols = getTable().getColumnSelection(true);

      // if both grouping and distinct is defined on a sub-table, and only a sub list of
      // columns is selected from the parent table, merging it would produce a query like:
      //  select distinct col1, sum(col3) from ...
      // instead of the more semantically correct:
      //  select col1, col3 from (select distinct col1, col2, sum(col3) from ...)
      // to support it correct, we need to introduce a sub-table to capture the distinct with
      // full column list. since this usage is not common, will not consider it for now.
      if(getTable().isDistinct() && isSubTable() && !isJoinSubTable() &&
         info.getGroupCount() + info.getAggregateCount() != cols.getAttributeCount())
      {
         return false;
      }

      GroupRef[] groups = info.getGroups();

      for(int i = 0; i < groups.length; i++) {
         if(!isGroupMergeable(groups[i])) {
            if("true".equals(SreeEnv.getProperty("mv.debug"))) {
               LOG.debug("Group {} is not mergeable", groups[i]);
            }

            return false;
         }
      }

      AggregateRef[] aggregates = info.getAggregates();

      for(int i = 0; i < aggregates.length; i++) {
         if(!isAggregateMergeable(aggregates[i])) {
            if("true".equals(SreeEnv.getProperty("mv.debug"))) {
               LOG.debug("Aggregate {} is not mergeable", aggregates[i]);
            }

            return false;
         }
      }

      // Derby rejects more than one DISTINCT aggregate in a select without a group by
      // ("Multiple DISTINCT aggregates are not supported at this time"), which the
      // per-aggregate check above cannot see, so aggregate the set in memory. Grouped
      // queries and other databases are unaffected.
      if(groups.length == 0 && isMultiDistinctUnsupported(aggregates)) {
         return false;
      }

      // if precondition/expression requires to add non-group column,
      // group by and having should be post processed
      for(int i = 0; !info.isEmpty() && i < used.getAttributeCount(); i++) {
         DataRef attr = used.getAttribute(i);
         GroupRef ref = info.getGroup(attr);

         if(ref == null) {
            if("true".equals(SreeEnv.getProperty("mv.debug"))) {
               LOG.debug("Specified column is not a group column: " + attr);
            }

            return false;
         }
      }

      return true;
   }

   /**
    * If there's a ranking condition with "Group Others" then we
    * shouldn't consider the aggregate info as merged since it
    * will be used later to apply the "Group Others" mainly for
    * chart topN
    */
   private boolean isRankingGroupCompatible() {
      ConditionListWrapper ranking = getRankingConditionList();
      ConditionList conds = ranking.getConditionList();

      for(int i = 0; i < conds.getSize(); i += 2) {
         final ConditionItem conditionItem = conds.getConditionItem(i);
         final XCondition xCondition = conditionItem.getXCondition();

         if(xCondition instanceof RankingCondition) {
            if(((RankingCondition) xCondition).isGroupOthers()) {
               return false;
            }

            AggregateInfo ainfo = getTable().getAggregateInfo();
            List<String> groups = Arrays.stream(ainfo.getGroups())
               .map(a -> a.getName()).collect(Collectors.toList());

            int idx = groups.indexOf(conditionItem.getAttribute().getName());

            // if the ranking column is nested group, can't handle it in RankingTableLens,
            // need to perform the grouping/ranking in SummaryFilter. (43730)
            if(idx > 0) {
               return false;
            }

            // if the ranking is by a data ref. need SummaryFilter to process.
            if(((RankingCondition) xCondition).getDataRef() != null) {
               return false;
            }
         }
      }

      return true;
   }

   /**
    * Check if a group is mergeable.
    * @param group the specified group.
    * @return <tt>true</tt> if mergeable, <tt>false</tt> otherwise.
    */
   private boolean isGroupMergeable(GroupRef group) {
      if(group.isTimeSeries()) {
         return false;
      }

      if(!isAttributeMergeable(group)) {
         if("true".equals(SreeEnv.getProperty("mv.debug"))) {
            LOG.debug("Group attribute is not mergeable: {}", group);
         }

         return false;
      }

      if(!isGroupOrderMergeable(group)) {
         if("true".equals(SreeEnv.getProperty("mv.debug"))) {
            LOG.error("Group order not mergeable: {}", group);
         }

         return false;
      }

      DataRef attr = getBaseAttribute(group);

      if(isSQLExpression(attr)) {
         UniformSQL sql = getUniformSQL();
         SQLHelper helper = sql == null ? null : getSQLHelper(sql);

         if(helper != null && !helper.supportsOperation(SQLHelper.EXPRESSION_GROUPBY)) {
            if("true".equals(SreeEnv.getProperty("mv.debug"))) {
               LOG.error("Expression group not supported: {}", attr);
            }

            return false;
         }
      }

      try {
         return !isSubQuery(getColumn(attr));
      }
      // date grouping function not available in this database
      catch(UnsupportedOperationException ex) {
         LOG.debug("Date grouping is not available in this database", ex);
         return false;
      }
   }

   /**
    * Check if is a sql expression.
    * @param ref the specified base data ref.
    * @return <tt>true</tt> if yes, <tt>false</tt> otherwise.
    */
   protected boolean isSQLExpression(DataRef ref) {
      if(!ref.isExpression()) {
         return false;
      }

      ColumnRef column = findColumn(ref);

      if(column == null) {
         return false;
      }

      return column.isSQL();
   }

   /**
    * Check if a group order is mergeable.
    * @param group the specified group.
    * @return <tt>true</tt> if mergeable, <tt>false</tt> otherwise.
    */
   protected boolean isGroupOrderMergeable(GroupRef group) {
      // named group? order is not mergeable
      return group.getNamedGroupAssembly() == null && isMergeableDataType(group);
   }

   /**
    * Check if an aggregate is mergeable.
    * @param aggregate the specified aggregate.
    * @return <tt>true</tt> if mergeable, <tt>false</tt> otherwise.
    */
   protected boolean isAggregateMergeable(AggregateRef aggregate) {
      if(!isAttributeMergeable(aggregate)) {
         return false;
      }

      if(aggregate.isPercentage()) {
         return false;
      }

      AggregateFormula formula = aggregate.getFormula();

      // the secondary column of a two column formula (covariance, correlation, weighted
      // average) is written into the SQL too, so it must be mergeable like the primary column
      if(formula != null && formula.isTwoColumns()) {
         DataRef secondary = aggregate.getSecondaryColumn();

         if(secondary != null && !isAttributeMergeable(secondary)) {
            return false;
         }
      }

      UniformSQL sql = getUniformSQL();

      if(sql == null) {
         return false;
      }

      SQLHelper helper = getSQLHelper(sql);

      if(helper == null) {
         return false;
      }

      if(formula == null || formula == AggregateFormula.MODE ||
         formula == AggregateFormula.FIRST ||
         formula == AggregateFormula.LAST ||
         formula == AggregateFormula.PRODUCT ||
         formula == AggregateFormula.CONCAT ||
         formula == AggregateFormula.NTH_LARGEST ||
         formula == AggregateFormula.NTH_SMALLEST ||
         formula == AggregateFormula.NTH_MOST_FREQUENT ||
         formula == AggregateFormula.PTH_PERCENTILE)
      {
         return false;
      }

      if(formula == AggregateFormula.MEDIAN) {
         return XUtil.supportMedian(helper);
      }

      // for derby, the integer column average will cause precision loss, so post execute.
      if("derby".equals(helper.getSQLHelperType()) && formula == AggregateFormula.AVG &&
         aggregate.getDataRef() != null &&
         XSchema.INTEGER.equals(aggregate.getDataRef().getDataType()))
      {
         return false;
      }

      String name = formula.getFormulaName().toLowerCase();
      return helper.supportsOperation(name);
   }

   /**
    * Check if the post condition list is mergeable.
    * @return <tt>true</tt> if mergeable, <tt>false</tt> otherwise.
    */
   public boolean isPostConditionListMergeable() throws Exception {
      if(!isSourceMergeable()) {
         return false;
      }

      // bind group by and having
      return isAggregateInfoMergeable0() && isPostConditionListMergeable0();
   }

   /**
    * Check if the post condition list is mergeable.
    * @return <tt>true</tt> if mergeable, <tt>false</tt> otherwise.
    */
   protected boolean isPostConditionListMergeable0() throws Exception {
      ConditionListWrapper wrapper = getPostConditionList();
      ConditionList conds = wrapper.getConditionList();
      return isConditionListMergeable(conds);
   }

   /**
    * Check if the sort information is mergeable.
    * @return <tt>true</tt> if mergeable, <tt>false</tt> otherwise.
    */
   public boolean isSortInfoMergeable() throws Exception {
      if(!isSourceMergeable()) {
         return false;
      }

      SortInfo info = getTable().getSortInfo();
      AggregateInfo aggregateInfo = getAggregateInfo();
      SortRef[] sorts = info.getSorts();

      // group by not empty? only sort on group/aggregate columns are permitted
      if(!aggregateInfo.isEmpty()) {
         for(int i = sorts.length - 1; i >= 0; i--) {
            AggregateRef aggregate = aggregateInfo.getAggregate(sorts[i]);
            GroupRef group = aggregateInfo.getGroup(sorts[i]);

            if(aggregate == null && group == null) {
               info.removeSort(sorts[i]);
            }
         }
      }

      return isSortInfoMergeable0(info);
   }

   /**
    * Check if a sort information is mergeable.
    * @param info the specified sort info.
    * @return <tt>true</tt> if mergeable, <tt>false</tt> otherwise.
    */
   protected boolean isSortInfoMergeable0(SortInfo info) throws Exception {
      if(info.isEmpty()) {
         return true;
      }

      JDBCQuery query = getQuery();

      if(query == null) {
         return false;
      }

      // for subquery, we will remove all the orderby fields, so here
      // we just ignore distinct_orderby and aggregate_orderby checks
      SQLHelper helper = SQLHelper.getSQLHelper(query.getDataSource(), box.getUser());

      // require explicit sorting if group output is not ordered
      // this is only for h2 so far. this condition can be removed if we change the
      // code to add an explicitly 'order by' along with 'group by'.
      // since this is only limited to h2 which is not used in production, the change
      // seems not justified. we should consider the change if it impact other databases
      if(!helper.supportsOperation(SQLHelper.GROUP_ORDERED)) {
         return false;
      }

      boolean disorder = isSubQuery() || helper.supportsOperation(SQLHelper.DISTINCT_ORDERBY);
      boolean aggorder = isSubQuery() || helper.supportsOperation(SQLHelper.AGGREGATE_ORDERBY);

      if(!disorder && getTable().isDistinct()) {
         return false;
      }

      SortRef[] sorts = info.getSorts();
      AggregateInfo ainfo = getTable().getAggregateInfo();

      if(sorts.length > 0) {
         // first/last is order sensitive, so don't merge the order by to sub-query.
         // otherwise the order on the sub-query will be lost in sql. (55974).
         for(int i = 0; i < ainfo.getAggregateCount(); i++) {
            AggregateFormula formula = ainfo.getAggregate(i).getFormula();

            if(formula == AggregateFormula.FIRST || formula == AggregateFormula.LAST) {
               return false;
            }
         }

         for(int i = 0; i < sorts.length; i++) {
            if(!isSortMergeable(sorts[i])) {
               return false;
            }

            DataRef ref = sorts[i].getDataRef();

            if(!aggorder && ref instanceof AggregateRef) {
               return false;
            }
         }
      }

      return true;
   }

   /**
    * Check if a sort is mergeable.
    * @param sort the specified sort.
    * @return <tt>true</tt> if mergeable, <tt>false</tt> otherwise.
    */
   protected boolean isSortMergeable(SortRef sort) {
      if(!isAttributeMergeable(sort)) {
         return false;
      }

      DataRef attr = getBaseAttribute(sort);

      try {
         return !isSubQuery(getColumn(attr)) && !isHiddenNiladicKeywordSort(sort);
      }
      // date grouping function not available in this database
      catch(UnsupportedOperationException ex) {
         LOG.debug("Date grouping is not available in this database", ex);
         return false;
      }
   }

   /**
    * Check if a sort is on a hidden column merged from an unquoted niladic keyword function
    * (current_date...). The column is not in the merged select list, and the helper reads an
    * order by keyword without a select item as a column and quotes it, so the sort is done
    * after the query, which selects the column (Bug #78489).
    */
   private boolean isHiddenNiladicKeywordSort(SortRef sort) {
      if(!(sort.getDataRef() instanceof ColumnRef)) {
         return false;
      }

      ColumnRef column = findColumn(sort.getDataRef());
      return !column.isVisible() && isNiladicKeywordSource(column, getColumn(column));
   }

   /**
    * Check if the ranking information is mergeable.
    * @return <tt>true</tt> if mergeable, <tt>false</tt> otherwise.
    */
   public boolean isRankingMergeable() throws Exception {
      if(!isSourceMergeable()) {
         return false;
      }

      ConditionListWrapper ranking = getRankingConditionList();
      ConditionList conds = ranking.getConditionList();
      return conds.getSize() == 0;
   }

   /**
    * Check if is sub query.
    * @param column the specified column.
    * @return <tt>true</tt> if sub query, <tt>false</tt> otherwise.
    */
   protected boolean isSubQuery(String column) {
      column = column == null ? null : column.toLowerCase();
      return column != null && column.startsWith("(select ");
   }

   /**
    * Check if is an qualified name.
    * @param name the specified name.
    * @return <tt>true</tt> if yes, <tt>false</tt> otherwise.
    */
   protected boolean isQualifiedName(String name) {
      return XUtil.isQualifiedName(name);
   }

   /**
    * Check if this query is for plan only.
    * @return <tt>true</tt> if for plan only, <tt>false</tt> otherwise.
    */
   public boolean isPlan() {
      return plan;
   }

   /**
    * Set the plan flag.
    * @param plan <tt>true</tt> if for plan only, <tt>false</tt> otherwise.
    */
   public void setPlan(boolean plan) {
      this.plan = plan;
   }

   /**
    * Get the number of child queries.
    */
   public int getChildCount() {
      return 0;
   }

   /**
    * Get the specified child query.
    */
   public AssetQuery getChild(int idx) {
      return null;
   }

   /**
    * Get a text description of how the query will be executed.
    * @return the text description.
    */
   public QueryNode getQueryPlan() throws Exception {
      setPlan(true);
      VariableTable vars = new VariableTable();

      merge(vars);

      if(!isSourceMergeable() || !isMergePreferred()) {
         if(this instanceof CubeQuery) {
            return getQueryNode(((CubeQuery) this).getCubeDefinition());
         }

         return null;
      }

      Principal user = box.getUser();

      if(user != null) {
         vars.put("_USER_", XUtil.getUserName(user));
         vars.put("_ROLES_", XUtil.getUserRoleNames(user));
         vars.put("_GROUPS_", XUtil.getUserGroups(user));
      }

      JDBCQuery query = getQuery();
      query = (JDBCQuery) XUtil.clearComments(query);
      UniformSQL sql = getUniformSQL();
      XSelection selection = sql.getSelection();
      // for sql plan, we always use the original aliases
      ((JDBCSelection) selection).setPlan(true);
      sql.clearCachedString();
      StringBuilder sb = new StringBuilder();

      sb.append(getVariablesString(query, vars));
      sb.append("[");
      sb.append(sql.toString().trim());
      sb.append("]");

      if(isQueryMergeable(false)) {
         sb.append("\n");
         sb.append(getPlanPrefix());
         sb.append(catalog.getString("common.queryMergeOK"));
      }

      if(getTable().isDistinct()) {
         sb.append("\n");
         sb.append(getPlanPrefix());
         sb.append(catalog.getString("common.distinctMerge"));
      }

      ColumnSelection columns = getTable().getColumnSelection();
      StringBuilder formulae = new StringBuilder();

      for(int i = 0; i < columns.getAttributeCount(); i++) {
         ColumnRef column = (ColumnRef) columns.getAttribute(i);

         if(column.isExpression() && !column.isProcessed()) {
            if(formulae.length() != 0) {
               formulae.append(", ");
            }

            if(formulae.length() == 0) {
               formulae.append("[");
            }

            formulae.append(column);
         }
      }

      if(formulae.length() != 0) {
         formulae.append("]");
         sb.append("\n");
         sb.append(getPlanPrefix());
         sb.append(catalog.getString("common.formulaMerge",
            formulae));
      }

      ConditionList preconds = getPreConditionList();

      if(preconds.getSize() != 0) {
         sb.append("\n");
         sb.append(getPlanPrefix());
         sb.append(catalog.getString("common.whereMerge"));
      }

      AggregateInfo ainfo = getAggregateInfo();

      if(!ainfo.isEmpty()) {
         sb.append("\n");
         sb.append(getPlanPrefix());
         sb.append(catalog.getString("common.groupByMerge"));
      }

      ConditionListWrapper wrapper = getPostConditionList();
      ConditionList postconds = wrapper.getConditionList();

      if(postconds.getSize() != 0) {
         if(ginfo.isCrosstab() ||
            getTable() instanceof RotatedTableAssembly)
         {
            // for crosstab or rotated table,
            // we do not process the post-aggregate condition list
            sb.append("\n");
            sb.append(getPlanPrefix());
            sb.append(
               catalog.getString("common.havingMergeIgnored"));
         }
         else {
            sb.append("\n");
            sb.append(getPlanPrefix());
            sb.append(catalog.getString("common.havingMerge"));
         }
      }

      if(this.sinfo != null && !this.sinfo.isEmpty()) {
         sb.append("\n");
         sb.append(getPlanPrefix());
         sb.append(catalog.getString("common.orderByMerge"));
      }

      wrapper = getRankingConditionList();
      ConditionList rconds = wrapper.getConditionList();

      if(rconds.getSize() != 0) {
         sb.append("\n");
         sb.append(getPlanPrefix());
         sb.append(catalog.getString("common.rankingMerge"));
      }

      return getQueryNode(sb.toString());
   }

   /**
    * Get query node.
    */
   protected QueryNode getQueryNode(String description) throws Exception {
      QueryNode qnode = new QueryNode(getTable().getName());
      qnode.setDescription(description);
      qnode.setTooltip(getTable().getDescription());
      qnode.setSQLType(isSourceMergeable());
      qnode.setIconPath(getIconPath());

      return qnode;
   }

   /**
    * Get query icon.
    */
   protected String getIconPath() {
      return "/inetsoft/report/gui/composition/images/query.png";
   }

   /**
    * Process variables.
    */
   protected String getVariablesString(XQuery query) throws Exception {
      return getVariablesString(query, null);
   }

   /**
    * Process variables.
    */
   protected String getVariablesString(XQuery query, VariableTable vars)
                                       throws Exception {
      Map<String, String> map = new HashMap<>();
      vars = vars == null ? box.getVariableTable() : vars;

      if(query != null) {
         // we need some build in variables, such as session data
         Enumeration<String> qvars = query.getAllDefinedVariables();

         while(qvars.hasMoreElements()) {
            XVariable xvar = query.getVariable(qvars.nextElement());
            map.put(xvar.getName(), xvar.getSource());
         }
      }

      UserVariable[] uvars = getAllVariables();
      String source0 = getTable().getName() + " condition";

      for(int i = 0; i < uvars.length; i++) {
         String name = uvars[i].getName();

         if(map.containsKey(name)) {
            continue;
         }

         String source = uvars[i].getSource();
         source = source == null ? source0 : source;
         map.put(name, source);
      }

      ArrayList list = new ArrayList(map.keySet());
      Collections.sort(list);
      StringBuilder sb = new StringBuilder();

      if(list.size() > 0) {
         VariableTable vars2 = new VariableTable();
         vars2.addAll(vars);
         vars2.setBaseTable(box.getVariableTable());

         sb.append(catalog.getString("Parameters") + ":\n");

         for(Object name : list) {
            Object varValue = vars2.get("" + name);

            if(varValue instanceof Object[]) {
               varValue = Arrays.toString((Object[]) varValue);
            }

            sb.append("  ");
            sb.append(name);
            sb.append("[");
            sb.append(map.get(name));
            sb.append("]: ");
            sb.append(varValue);
            sb.append("\n");
         }

         sb.append("\n");
      }

      return sb.toString();
   }

   /**
    * Get date group option.
    */
   protected int getDateGroup(GroupRef group) {
      int date = group.getDateGroup();

      if(date != XConstants.NONE_DATE_GROUP) {
         return date;
      }

      DataRef ref0 = group;

      while(ref0 instanceof DataRefWrapper) {
         ref0 = ((DataRefWrapper) ref0).getDataRef();

         if(ref0 instanceof DateRangeRef) {
            return ((DateRangeRef) ref0).getDateOption();
         }
      }

      return date;
   }

   /**
    * Get all varibles of the list.
    *
    * @return the UserVarible array.
    */
   private UserVariable[] getAllVariables() {
      Set vars = new HashSet();
      ConditionList conds = getPreConditionList();

      if(conds != null) {
         UserVariable[] vars0 = conds.getAllVariables();

         if(vars0 != null && vars0.length > 0) {
            vars.addAll(Arrays.asList(vars0));
         }
      }

      ConditionListWrapper wrapper = getPostConditionList();

      if(wrapper != null) {
         conds = wrapper.getConditionList();

         if(conds != null) {
            UserVariable[] vars0 = conds.getAllVariables();

            if(vars0 != null && vars0.length > 0) {
               vars.addAll(Arrays.asList(vars0));
            }
         }
      }

      wrapper = getRankingConditionList();

      if(wrapper != null) {
         conds = wrapper.getConditionList();

         if(conds != null) {
            UserVariable[] vars0 = conds.getAllVariables();

            if(vars0 != null && vars0.length > 0) {
               vars.addAll(Arrays.asList(vars0));
            }
         }
      }

      UserVariable[] uvars = new UserVariable[vars.size()];
      vars.toArray(uvars);

      return uvars;
   }

   /**
    * Check a column is an aggregate column.
    */
   private final AggregateFormula getAggregate(DataRef wref, DataRef ref, PreAssetQuery wquery) {
      if(ref == null) {
         return null;
      }

      AggregateInfo ainfo = gmerged ? ginfo : getAggregateInfo();
      AggregateRef[] aggs = ainfo == null || ainfo.isEmpty() ?
         null : ainfo.getAggregates(ref);
      boolean agg = aggs != null && aggs.length > 0;

      if(agg || wquery == null) {
         return agg ? aggs[0].getFormula() : null;
      }

      return wquery.getAggregate(null, wref, null);
   }

   protected final XMetaInfo fixMetaInfo(XMetaInfo info, DataRef qref, DataRef cref) {
      return fixMetaInfo(info, qref, cref, null);
   }

   /**
    * Fix XMetaInfo, if the column is part date level option, it not support
    * drill.
    * @param info the meta info to be fixed.
    * @param wref the wrapped query's table data ref.
    * @param cref current query table's data ref in column selections.
    * @param wquery the query wraps in current query.
    */
   protected final XMetaInfo fixMetaInfo(XMetaInfo info, DataRef wref,
                                         DataRef cref, PreAssetQuery wquery) {
      DateRangeRef range = XUtil.findDateRage(wref);
      info = info == null ? null : info.clone();

      // apply default format for date range ref properly
      if(range != null) {
         int dateLevel = range.getDateOption();
         String dtype = range.getOriginalType();
         SimpleDateFormat dfmt = XUtil.getDefaultDateFormat(dateLevel, dtype);

         if(dfmt != null) {
            String fmt = TableFormat.DATE_FORMAT;
            String spec = dfmt.toPattern();
            XFormatInfo finfo = new XFormatInfo(fmt, spec);
            info = info == null ? new XMetaInfo() : info;
            info.setXFormatInfo(finfo);
            info.setProperty("autoCreatedFormat", "true");
         }
         else if(info != null && dateLevel != DateRangeRef.NONE_INTERVAL) {
            info.setXFormatInfo(null);
         }
      }

      // set original data type for the meta info, so when in GroupFilter,
      // SummaryFilter and CrossTabFilter will know the base data type is
      // time or not
      if(info != null) {
         info.setProperty("columnDataType",
            range == null ? null : range.getOriginalType());
      }

      int dateLevel = 0;
      AggregateFormula formula = getAggregate(wref, cref, wquery);
      boolean drill = formula == null;

      if(range != null) {
         dateLevel = range.getDateOption();
         drill = range.isApplyAutoDrill();

         // fix bug1260933656319, user created range ref,
         // ignore its drill seems more reasonable
         if(!range.isAutoCreate()) {
            drill = false;
         }
      }

      // part level? neither format nor auto drill is meaningful
      if(info != null && (dateLevel & XConstants.PART_DATE_GROUP) != 0) {
         info.setXDrillInfo(null);
      }

      // do not apply auto drill if date range ref says no
      if(info != null && !drill) {
         info.setXDrillInfo(null);
      }

      // date range ref as aggregate? date format is meaningless
      if(info == null || "true".equalsIgnoreCase(info.getProperty("autoCreatedFormat"))) {
         Util.removeIncompatibleMetaInfo(info, formula == null || formula.getDataType() == null
            ? null : new SumFormula());
      }

      return info;
   }

   /**
    * Execute an expression value (js) for condition.
    */
   public static Object execScriptExpression(String exp, Condition cond,
                                             VariableTable vtable,
                                             AssetQuerySandbox box)
   {
      return execScriptExpression(exp, cond, box, box.getScope());
   }

   /**
    * Execute an expression value (js) for condition in the given scope.
    */
   private static Object execScriptExpression(String exp, Condition cond,
                                              AssetQuerySandbox box, ScriptScope scope0)
   {
      ScriptEnv senv = box.getScriptEnv();
      Object val = null;
      ScriptScope scope = null;
      // a condition expression is written by end users, run it restricted (bug #77396)
      boolean restricted = FormulaContext.isRestricted();

      try {
         ViewsheetSandbox vbox = box.getViewsheetSandbox();
         Viewsheet vs = vbox == null ? null : vbox.getViewsheet();
         FormulaContext.setRestricted(true);
         val = senv.exec(ScriptStateLint.checkCondition(senv.compile(exp), exp, scope0, "condition"),
                         scope = scope0, null, vs);
      }
      catch(Exception ex) {
         String suggestion = senv.getSuggestion(ex, null, scope);
         String msg = "Script error: " + ex.getMessage() +
            (suggestion != null ? "\nTo fix: " + suggestion : "") +
            "\nScript failed:\n" + XUtil.numbering(exp);

         if(LOG.isDebugEnabled()) {
            LOG.debug(msg, ex);
         }
         else {
            LOG.warn(msg);
         }

         // keep unavailable data or a load failure as the cause (bug #78450) and a timeout's
         // or cancel's stop (bug #78212), or a reader caches the failure
         ScriptException se = new ScriptException(msg, DataUnavailable.causeInChain(ex));
         se.setStopped(ScriptTimeoutGuard.isStop(ex));
         throw se;
      }
      finally {
         FormulaContext.setRestricted(restricted);
      }

      return getScriptValue(val, cond);
   }

   /**
    * Get script value for condition.
    * @param val value returned from javascript.
    */
   public static Object getScriptValue(Object val, Condition cond) {
      if(cond.getOperation() == Condition.DATE_IN && val instanceof String) {
         return val;
      }
      else if(isNonNumericPatternScriptValue(val, cond)) {
         // Bug #82491: keep a pattern such as 2% or _1 as text, it matches no row
         return val.toString();
      }
      else if(val instanceof Object[]) {
         Object[] objs = (Object[]) val;

         for(int j = 0; j < objs.length; j++) {
            objs[j] = getScriptValue(objs[j], cond.getType());
         }
      }
      else if(!(val instanceof ColumnRef)) {
         val = getScriptValue(val, cond.getType());
      }

      return val;
   }

   /**
    * Check if a script result is a like, starting with or contains value of a numeric
    * condition that is not a number (e.g. 2% or _1). It is kept as text instead of being
    * converted to the default number 0, so it matches no row (bug #82491).
    * @param val value returned from javascript.
    * @param cond the condition the value is computed for.
    */
   public static boolean isNonNumericPatternScriptValue(Object val, XCondition cond) {
      return val instanceof CharSequence && cond instanceof Condition &&
         ((Condition) cond).isNonNumericPatternValue(val.toString());
   }

   /**
    * Get the script value object.
    * @param val the value to be get
    * @param type the data type of the value.
    * @return the script value.
    */
   private static Object getScriptValue(Object val, String type) {
      if(val instanceof java.util.Date) {
         val = Condition.getDateObject(type, val);
      }
      else if(val != null) {
         Double fractional = Condition.getFractionalIntegralValue(type, val);
         val = fractional != null ? fractional : Condition.getObject(type, val.toString());
      }

      return val;
   }

   /**
    * Pre condition list handler.
    */
   protected class PreConditionListHandler extends ConditionListHandler {
      /**
       * Constructor.
       */
      public PreConditionListHandler() {
         super();

         // use prefix to avoid name conflict among main query and
         // sub queries, which might be a serious but secret problem
         int random = ((int) (new Random().nextDouble() * 100000));
         prefix = "dataselcond" + random + "_";

         try {
            mergeable = isPreConditionListMergeable();
         }
         catch(Exception ex) {
            mergeable = false;
         }
      }

      /**
       * Get an XExpression. If the value is a DataRef, a field is created.
       * Otherwise the value is added to the VariableTable and a variable
       * expression is returned.
       */
      @Override
      protected XExpression getExpression(Condition cond, Object val,
                                          VariableTable vars, boolean forCondition)
      {
         if(val instanceof ExpressionValue) {
            ExpressionValue eval = (ExpressionValue) val;
            String exp = eval.getExpression();
            VariableTable vtable = box.getVariableTable();
            vtable = vtable == null ? new VariableTable() : vtable;
            String varName = null;
            Object vval = null;

            if(eval.getType().equals(ExpressionValue.SQL)) {
               int idx1 = exp.indexOf("$(");
               int idx2 = exp.indexOf(')');

               if(idx1 >= 0 && idx2 > idx1 + 2) {
                  varName = exp.substring(idx1 + 2, idx2);
                  String valStr = "";

                  try {
                     vval = vtable.get(varName);
                  }
                  catch(Exception ex) {
                     vval = null;
                  }

                  if(vval != null) {
                     // the value is spliced as SQL text that VarSQL never sees,
                     // so escape its string literals here (Bug #79742)
                     valStr = getSQLLiteral(vval, isBackslashEscapeChar());
                  }

                  exp = valStr == null || valStr.length() == 0 ? exp :
                     exp.substring(0, idx1) + valStr + exp.substring(idx2 + 1);
               }

               return new XExpression(parseFieldExpression(exp, format),
                  XExpression.EXPRESSION);
            }
            else if(box.isScriptPoolMode()) {
               // in pool mode the shared scope is never given a query's mode (bug #76960),
               // so the script gets a view with this query's own mode (bug #77123)
               val = execScriptExpression(exp, cond, box, box.getScope().queryView(vtable, mode));
            }
            else {
               val = execScriptExpression(exp, cond, vtable, box);
            }
         }

         if(!isPlan()) {
            // not the 3-argument overload, which would skip the check of a fractional value
            // on an integral column (Bug #84665)
            return super.getExpression(cond, val, vars, forCondition);
         }

         if(val instanceof DataRef) {
            return dataRefToExpression((DataRef) val);
         }
         else {
            String text = AbstractCondition.getValueSQLString(val);
            return new XExpression(text, XExpression.EXPRESSION);
         }
      }

      /**
       * Get the SQL text of a variable value spliced into an SQL expression. It is
       * {@link AbstractCondition#getValueSQLString} with every string escaped for the
       * query's dialect, also inside an array (an IN list).
       */
      private String getSQLLiteral(Object value, boolean backslashEscape) {
         if(value instanceof String) {
            return "'" + VarSQL.escapeSQLLiteralValue((String) value, '\'', backslashEscape) +
               "'";
         }
         else if(value instanceof Object[]) {
            Object[] arr = (Object[]) value;
            StringBuilder builder = new StringBuilder();

            for(int i = 0; i < arr.length; i++) {
               if(i != 0) {
                  builder.append(",");
               }

               builder.append(getSQLLiteral(arr[i], backslashEscape));
            }

            return builder.toString();
         }

         return AbstractCondition.getValueSQLString(value);
      }

      /**
       * Check if the dialect of the query's data source treats a backslash as an
       * escape character in a string literal (e.g. MySQL), as JDBCHandler does for VarSQL.
       */
      private boolean isBackslashEscapeChar() {
         UniformSQL sql = getUniformSQL();
         SQLHelper helper = sql == null ? null : PreAssetQuery.this.getSQLHelper(sql);
         return helper != null && helper.isBackslashEscapeChar();
      }

      /**
       * Parse the fields in expression.
       * @param exp the expression to be parsed.
       * @param format the specified atttribute format.
       * @return the string representation of the expression.
       */
      protected String parseFieldExpression(String exp, AttributeFormat format)
      {
         StringBuilder expstr = new StringBuilder();
         int start;
         int end;

         while((start = exp.indexOf("field['")) != -1) {
            end = exp.length() <= start + 7 ? -1 : exp.indexOf("']", start + 7);

            if(end == -1) {
               break;
            }

            if(start + 7 > end) {
               break;
            }

            String name = exp.substring(start + 7, end);
            expstr.append(exp.substring(0, start));
            int index = name.lastIndexOf('.');
            String entity = index == -1 ? null : name.substring(0, index);
            String attr = index == -1 ? name : name.substring(index + 1);
            AttributeRef attribute = new AttributeRef(entity, attr);
            name = format.format(attribute);

            if(name == null) {
               if(entity != null) {
                  attribute = new AttributeRef(null, entity + "." + attr);
                  name = format.format(attribute);
               }

               if(name == null) {
                  LOG.warn("Failed to parse formula, attribute not found: {} in {}",
                           attribute, exp);
                  return "'" + catalog.getString("Invalid Formula") + "'";
               }
            }

            // sub query? not allowed
            if(isSubQuery(name)) {
               return null;
            }
            // an expression? bracket it
            else if(!isQualifiedName(name)) {
               expstr.append('(');
               expstr.append(name);
               expstr.append(')');
            }
            else {
               expstr.append(quoteColumn(name));
            }

            exp = exp.substring(end + 2);
         }

         expstr.append(exp);
         return expstr.toString();
      }

      /**
       * Get an XExpression. Strip the quotes of a string value.
       * @param sqlTypes use the sqlTypes to strip the quotes.
       * @param value the value to be striped.
       * @return the XExpression of the value.
       */
      @Override
      protected String getStripQuotesString(SQLTypes sqlTypes, Object value) {
         if(value instanceof ExpressionValue) {
            value = ((ExpressionValue) value).getExpression();
         }

         return sqlTypes.stripQuotes(value);
      }

      /**
       * Create XFilterNode Item.
       * @param item the specified condition item.
       * @param vars the specified variable table.
       */
      @Override
      protected XFilterNodeItem createItem(ConditionItem item,
                                           VariableTable vars) {
         ColumnRef column = findColumn(item.getAttribute());
         Condition cond = (Condition) item.getXCondition();
         cond.replaceVariable(vars);
         DataRef base = getBaseAttribute(column);
         String col = PreAssetQuery.this.getColumn(column);
         XExpression field;
         DataRef ref = null;

         if(column != null) {
            ref = column.getDataRef();
         }

         // must be expression
         if(ref instanceof DataRefWrapper) {
            ref = ((DataRefWrapper) ref).getDataRef();

            if(ref instanceof AttributeRef) {
               DataRef bref = ref;
               ColumnSelection cols = PreAssetQuery.this.getTable().getColumnSelection();
               int index = cols.indexOfAttribute(bref);

               if(index >= 0) {
                  bref = cols.getAttribute(index);
               }
               else {
                  DataRef bref2 = cols.getAttribute(bref.getName(), false);

                  if(bref2 != null) {
                     bref = bref2;
                  }
               }

               UniformSQL nsql = PreAssetQuery.this.getUniformSQL();
               XSelection nselection = nsql.getSelection();
               String bcol = PreAssetQuery.this.getColumn(bref);

               if(col == null || bcol == null) {
                  throw new MessageException(col == null ?
                     catalog.getString("common.notFoundBaseColumn", bref.getName()) :
                     catalog.getString("common.notFoundExceptionBaseColumn", bref.getName()));
               }

               nselection.setBaseColumn(col, bcol);
            }
         }

         if(base.isExpression()) {
            field = new XExpression(col, XExpression.EXPRESSION);
         }
         else if(!isQualifiedName(col)) {
            field = new XExpression(col, XExpression.EXPRESSION);
         }
         else {
            field = new XExpression(col, XExpression.FIELD);
         }

         // keep the quoting of a column written as a quoted identifier (Bug #77786)
         int bidx = base.isExpression() ? -1 : getQuotedSourceIndex(column, col);

         if(bidx >= 0) {
            field = new XExpression(col, XExpression.FIELD);
            field.setQuote("`".equals(getSQLHelper(getUniformSQL()).getQuote()) ?
                              XExpression.QUOTE_SINGLE : XExpression.QUOTE_DOUBLE);
            field.setQuotedColumn(getQuotedSourceSegment(bidx));
         }

         // Some JDBC drivers misreport a logically boolean column's SQL type (e.g. as
         // VARCHAR instead of BOOLEAN/BIT) in their column metadata. Trusting that over
         // the worksheet column's own logical type causes fixConditionValue() below to
         // "fix" an already-correct Boolean condition value into a String, which some
         // databases (e.g. H2) then refuse to compare against the actual BOOLEAN column.
         // The worksheet's logical type is authoritative here, so check it first.
         if(item.getAttribute() != null && XSchema.BOOLEAN.equals(item.getAttribute().getDataType())) {
            field.setSqlType(java.sql.Types.BOOLEAN);
         }
         // An expression column has no database column behind it, so a sqlType on its
         // ref is not the type of the expression. Assets saved before Bug #71789 store
         // the old VARCHAR default on every ColumnRef, and fixConditionValue() would then
         // turn a numeric = / <> value into a String (Bug #82379).
         else if(base.isExpression()) {
            // leave the sqlType unset, the condition value is already typed by dataType;
            // only let a Float value be bound as a decimal per the columns it is built on
            field.setFloatAsDecimal(isFloatAsDecimal(column));
            field.setFloatAsReal(isAllRealExpression(column));
            field.setCompareAsDouble(true);
         }
         // A mirror table (e.g. the runtime mirror a viewsheet selection is set on) refers to
         // an expression column of its source table as a plain attribute of that table, so
         // the check above does not see the expression. Treat it the same (Bug #83026).
         else if(getMirroredExpression(column) != null) {
            field.setFloatAsDecimal(isFloatAsDecimal(getMirroredExpression(column)));
            field.setFloatAsReal(isAllRealExpression(getMirroredExpression(column)));
            field.setCompareAsDouble(true);
         }
         // The output of an aggregate is not a database column either: its sqlType is the
         // VARCHAR default, so leave it unset and keep a numeric value numeric (Bug #82976).
         // Bug #83922: the database's decimal of an aggregate (e.g. an AVG with 38 digits) is
         // stored as a double, which is the value of the selection item, so compare it with the
         // aggregate in double space, as in memory (Oracle, DB2, Derby and H2 compare in decimal
         // space otherwise and never match)
         else if(isMirroredAggregate(column)) {
            int aggSqlType = isTextComparable(cond) ?
               getCharacterAggregateSqlType(getMirroredAggregate(column)) : -1;

            // MAX/MIN of a character column is text, bind a number as its text for = and one of
            // (Bug #82976); a range keeps comparing in double space, text order is wrong there
            if(aggSqlType != -1) {
               field.setSqlType(aggSqlType);
            }
            else {
               // sqlType stays unset
               field.setCompareAsDouble(true);
               field.setAggregateOutput(true);
            }
         }
         else if(ref instanceof AttributeRef attributeRef && attributeRef.isSqlTypeSet()) {
            field.setSqlType(((AttributeRef) ref).getSqlType());
         }
         else if(item.getAttribute() instanceof ColumnRef columnRef && columnRef.isSqlTypeSet()) {
            int sqlType = ((ColumnRef) item.getAttribute()).getSqlType();
            field.setSqlType(sqlType);
         }
         // Bug #85425: a column with no sql type, such as one of a free SQL query, typed double
         // can be a decimal on the database with more digits than the double of its value
         // (DECIMAL(12,4) / 3, or / 6 * 3), which never equals that double in decimal space.
         // The column's own type is checked too, so a condition saved as double on a column
         // that is now text is not cast to double.
         else if(item.getAttribute() != null &&
            XSchema.DOUBLE.equals(item.getAttribute().getDataType()) &&
            XSchema.DOUBLE.equals(column.getDataType()))
         {
            field.setCompareAsDouble(true);
         }

         // the hook, not createCondNode, so an Oracle blank pair is honoured (#83180)
         XFilterNode node = createItemNode(item, cond, field, vars);
         return new XFilterNodeItem(node, item.getLevel());
      }

      /**
       * Create XFilterNode.
       */
      @Override
      protected XFilterNode createCondNode(Condition cond, XExpression field,
                                           VariableTable vars) {
         try {
            SubQueryValue sub = (cond instanceof AssetCondition) ?
               ((AssetCondition) cond).getSubQueryValue() : null;
            UniformSQL subsql = sub == null ? null :
               createSubQueryUniformSQL(sub, vars, cond.getOperation());
            XExpression subexp = subsql == null ? null : new XExpression(
               subsql, XExpression.SUBQUERY);

            if(subexp == null) {
               return super.createCondNode(evalPatternScriptValue(cond), field, vars);
            }

            XFilterNode condnode;
            String op;

            // operators '=', '>=', '<=', '>', '<' and one of suppport sub query; the
            // comparisons use ANY semantics, same as Condition.evaluate (bug #82411)
            switch(cond.getOperation()) {
            case XCondition.LESS_THAN:
               op = cond.isEqual() ? "<= any" : "< any";
               break;
            case XCondition.GREATER_THAN:
               op = cond.isEqual() ? ">= any" : "> any";
               break;
            case XCondition.ONE_OF:
            case XCondition.CONTAINS:
               op = "in";
               break;
            default: // EQUAL_TO
               op = "=";
               break;
            }

            condnode = new XBinaryCondition(field, subexp, op);
            condnode.setIsNot(cond.isNegated());
            return condnode;
         }
         catch(ScriptException ex) {
            // a throwing script condition must not be swallowed into an always-true condition,
            // which would silently return unfiltered rows
            throw ex;
         }
         catch(Exception ex) {
            // a stopped condition script fails the query, ignoring the node would run it
            // unfiltered and cache the wrong rows (bug #78212)
            ScriptTimeoutGuard.rethrowStop(ex);
            // so does a condition script that read unavailable data or a table that failed
            // to load (bug #78450)
            DataUnavailable.rethrow(ex);
            TableLoadException.rethrow(ex);

            if(!"no parameter set.".equals(ex.getMessage())) {
               LOG.warn("Failed to create condition", ex);
            }

            // ignore the node
            return new XBinaryCondition(field, field, "=");
         }
      }

      /**
       * Evaluate the JavaScript value of a like, starting with or contains condition on a
       * numeric column before the node is created (bug #82491). The always-false check of a
       * pattern that is not a number (e.g. '2%') looks at the value, and an unevaluated
       * expression was only run when the LIKE literal was written, so the database got a
       * real LIKE. The result goes into a copy of the condition, never into the shared
       * worksheet condition, and the copy holds the result, so the script runs once. A script
       * error is thrown to the caller, as from getExpression().
       * @return the copy holding the script result, or the condition itself.
       */
      private Condition evalPatternScriptValue(Condition cond) {
         int op = cond.getOperation();

         if(op != XCondition.LIKE && op != XCondition.STARTING_WITH &&
            op != XCondition.CONTAINS || !XSchema.isNumericType(cond.getType()) ||
            cond.getValueCount() != 1 || !(cond.getValue(0) instanceof ExpressionValue eval) ||
            !ExpressionValue.JAVASCRIPT.equals(eval.getType()))
         {
            return cond;
         }

         String exp = eval.getExpression();
         Object val;

         // the same scope as getExpression()
         if(box.isScriptPoolMode()) {
            VariableTable vtable = box.getVariableTable();
            vtable = vtable == null ? new VariableTable() : vtable;
            val = execScriptExpression(exp, cond, box, box.getScope().queryView(vtable, mode));
         }
         else {
            val = execScriptExpression(exp, cond, box.getVariableTable(), box);
         }

         Condition copy = cond.clone();
         copy.setValue(0, val);
         return copy;
      }

      /**
       * Convert a DataRef to an XExpression.
       */
      @Override
      protected XExpression dataRefToExpression(DataRef ref) {
         String col = PreAssetQuery.this.getColumn(ref);

         if(!ref.isExpression() && isQualifiedName(col)) {
            col = quoteColumn(col);
         }

         if(ref instanceof ColumnRef) {
            ref = ((ColumnRef) ref).getDataRef();
         }

         // must be expression
         if(ref instanceof DataRefWrapper) {
            ref = ((DataRefWrapper) ref).getDataRef();

            if(ref instanceof AttributeRef) {
               AttributeRef bref = (AttributeRef) ref;
               UniformSQL nsql = PreAssetQuery.this.getUniformSQL();
               XSelection nselection = nsql.getSelection();
               String bcol = PreAssetQuery.this.getColumn(bref);
               nselection.setBaseColumn(col, bcol);
            }
         }

         return new XExpression(col, XExpression.EXPRESSION);
      }

      /**
       * Get the column.
       */
      private DataRef getColumn(ColumnSelection columns, DataRef ref) {
         int idx = columns.indexOfAttribute(ref);

         if(idx >= 0) {
            return columns.getAttribute(idx);
         }

         // column selection might come from the mirror table. For this case,
         // we need to compare attribute only
         String name = getAttribute(ref);

         for(int i = 0; i < columns.getAttributeCount(); i++) {
            ColumnRef col = (ColumnRef) columns.getAttribute(i);

            if(col.getAttribute().equals(name)) {
               return col;
            }
         }

         return ref;
      }

      private String getAttribute(DataRef ref) {
         if(!(ref instanceof ColumnRef)) {
            return ref.getAttribute();
         }

         ColumnRef column = (ColumnRef) ref;
         String alias = column.getAlias();
         return alias == null || alias.length() == 0 ?
            ref.getAttribute() : alias;
      }

      /**
       * Create the sub query uniform sql of a sub query value.
       * @param sub the specified sub query value.
       * @param vars the specified variable table.
       */
      protected UniformSQL createSubQueryUniformSQL(SubQueryValue sub,
                                                    VariableTable vars,
                                                    int op)
         throws Exception
      {
         TableAssembly table = sub.getTable();
         ColumnSelection columns = table.getColumnSelection(false);
         DataRef subref = sub.getAttribute();
         subref = getColumn(columns, subref);

         // hide the other columns
         if(!sub.isCorrelated()) {
            for(int i = 0; i < columns.getAttributeCount(); i++) {
               ColumnRef column = (ColumnRef) columns.getAttribute(i);
               column.setVisible(column.equals(subref));
            }
         }

         AssetQuery query = AssetQuery.createAssetQuery(
            table, fixSubQueryMode(mode), box, true, -1L, false, true);
         query.setSubQuery(true);

         if(sub.isCorrelated()) {
            op |= XCondition.CORRELATED;
         }

         query.setSubQueryOption(op);
         query.setWhereSubQuery(true);
         query.plan = PreAssetQuery.this.plan;
         UniformSQL sql = null;

         if(!sub.isCorrelated()) {
            query.merge(vars);
            sql = query.getUniformSQL();

            // ordering in subquery is not needed
            sql.removeAllOrderByFields();
         }
         // sub query correlated? change where clause
         else if(sub.isCorrelated()) {
            DataRef subattr = sub.getSubAttribute();
            DataRef mainattr = sub.getMainAttribute();
            ColumnRef subcolumn = (ColumnRef) getColumn(columns, subattr);
            ColumnRef maincolumn = findColumn(mainattr);
            String maincol = PreAssetQuery.this.getColumn(maincolumn);
            query.merge(vars);
            String subcol = query.getColumn(subcolumn);
            UniformSQL basesql = query.getUniformSQL();

            // ordering in subquery is not needed
            basesql.removeAllOrderByFields();

            // create the sub-query
            // we can't just use the base query directly in subquery condition.
            // if the main query selects from the same base query as the
            // subquery, it would result in the subquery table sharing the
            // same table name as the main query, which makes the condition
            // incorrect, e.g.
            //   select ... from (basetbl sql ...) basetbl
            //     where val = (select col from (basetbl sql ...) basetbl
            //                  where basetbl.subcol = basetbl.subcol)
            // but it really should be:
            //   select ... from (basetbl sql ...) basetbl
            //     where val = (select col from (basetbl sql ...) subquery
            //                  where basetbl.subcol = subquery.subcol)
            sql = new UniformSQL();
            sql.addTable(sub.getQuery(), basesql);

            String subRefColumnName = subref.getAttribute();

            if(subref instanceof ColumnRef && ((ColumnRef) subref).getAlias() != null) {
               subRefColumnName = ((ColumnRef) subref).getAlias();
            }

            String subColumnName = subcolumn.getAlias() != null ?
               subcolumn.getAlias() : subcolumn.getAttribute();

            // select the aggregate column
            sql.getSelection().addColumn(
               XUtil.quoteName(subRefColumnName, getSQLHelper(sql)));

            // Need to quote expression column names too and use the table name of the
            // subquery so that the query becomes:
            //   select ... from (basetbl sql ...) basetbl
            //     where val = (select exprCol from (select 'some expression' as exprCol) subquery
            //                  where basetbl.subcol = subquery.exprCol)
            if(subcolumn.isExpression() ||
               (!subcolumn.isExpression() && query.isQualifiedName(subcol)))
            {
               // use the table name of the subquery
               subcol = XUtil.quoteAlias(sub.getQuery(), getSQLHelper(sql)) + "." +
                  XUtil.quoteNameSegment(subColumnName, getSQLHelper(sql));
            }

            XExpression subexp = new XExpression(subcol, XExpression.EXPRESSION);

            // not expression? quote it
            if(!maincolumn.isExpression() && isQualifiedName(maincol)) {
               maincol = quoteColumn(maincol);
            }

            XExpression mainexp = new XExpression(maincol, XExpression.EXPRESSION);
            XFilterNode condition = new XBinaryCondition(subexp, mainexp, "=");

            // create condition
            sql.setWhere(condition);
         }

         // @by larryl, additional columns may be added to the sql
         // (e.g. order by of expression), which would cause sql to fail since
         // a subquery should always be a single colum. This is a safty net
         // that removes any unnecessary columns.
         XSelection cols = sql.getSelection();

         String attr = query.getColumn(sub.getAttribute());
         int idx = cols.indexOf(attr);

         // @by mikec, for column which is used as an aggregate column,
         // should search it in the aggregate info list.
         if(idx < 0) {
            if(query.ginfo != null) {
               AggregateRef[] arefs = query.ginfo.getAggregates();

               for(int i = 0; i < arefs.length; i++) {
                  if(Tool.equals(sub.getAttribute(), arefs[i].getDataRef())) {
                     attr = getAggregateExpression(arefs[i]);
                     idx = cols.indexOf(attr);
                     break;
                  }
               }
            }
         }

         if(idx >= 0) {
            for(int i = cols.getColumnCount() - 1; i >= 0; i--) {
               if(i != idx && idx >= 0) {
                  cols.removeColumn(i);
               }
            }
         }

         return sql;
      }

      private boolean mergeable;
   }

   /**
    * Post condition list handler.
    */
   protected class PostConditionListHandler extends PreConditionListHandler {
      // true while the node of a condition on an aggregate that may be an integer is created
      private boolean integralResultPossible;

      /**
       * Constructor.
       */
      public PostConditionListHandler() {
         super();
      }

      /**
       * Create XFilterNode Item.
       * @param item the specified condition item.
       * @param vars the specified variable table.
       */
      @Override
      protected XFilterNodeItem createItem(ConditionItem item,
                                           VariableTable vars) {
         DataRef ref = item.getAttribute();

         // the aggregate is on the item itself, or found by the column the item names
         AggregateRef compared = ref instanceof AggregateRef aref ?
            aref : findAggregate(ref);
         integralResultPossible = compared != null && isIntegralResultPossible(compared);

         try {
            return ref instanceof AggregateRef ?
               createAggregateItem(item, vars) : super.createItem(item, vars);
         }
         finally {
            integralResultPossible = false;
         }
      }

      private XFilterNodeItem createAggregateItem(ConditionItem item, VariableTable vars) {
         AggregateRef aggregate = (AggregateRef) item.getAttribute();
         Condition cond = (Condition) item.getXCondition();
         XExpression field;
         String col = getAggregateExpression(aggregate);
         cond.replaceVariable(vars);

         field = new XExpression(col, XExpression.EXPRESSION);
         DataRef secondary = aggregate.getSecondaryColumn();
         field.setFloatAsDecimal(isFloatAsDecimal(aggregate.getDataRef()) &&
                                    (secondary == null || isFloatAsDecimal(secondary)));

         // Bug #82976: PostgreSQL types SUM, MIN and MAX of a REAL column as real, and compares
         // a double parameter with the widened real, so the Double of the selection list never
         // matches. Mark the field REAL so the Double is bound as the Float it is the text of.
         // AVG is not marked, PostgreSQL returns it as double precision.
         if(isRealAggregate(aggregate)) {
            field.setSqlType(java.sql.Types.REAL);
         }
         // MAX/MIN of a character column is text, bind a number as its text (Bug #82976)
         else if(isTextComparable(cond) && getCharacterAggregateSqlType(aggregate) != -1) {
            field.setSqlType(getCharacterAggregateSqlType(aggregate));
         }

         XFilterNode node = createItemNode(item, cond, field, vars);

         return new XFilterNodeItem(node, item.getLevel());
      }

      /**
       * Bug #85575: the sql SUM or COUNT of an integer column is an integer, while StyleBI
       * declares it double. The database types a "?" from the aggregate and narrows a
       * fraction bound to it (Derby and HSQLDB turn 1626.5 into 1626), so write the fraction
       * of such a comparison as a literal.
       */
      @Override
      protected boolean isFractionalLiteralValue(Condition cond, Object value) {
         if(super.isFractionalLiteralValue(cond, value)) {
            return true;
         }

         String type = cond.getType();
         int op = cond.getOperation();

         return integralResultPossible &&
            (XSchema.DOUBLE.equals(type) || XSchema.FLOAT.equals(type) ||
             XSchema.DECIMAL.equals(type)) &&
            op != XCondition.LIKE && op != XCondition.STARTING_WITH &&
            op != XCondition.CONTAINS &&
            // the check of a finite number with a fraction, of a number or its text
            Condition.getFractionalIntegralValue(XSchema.INTEGER, value) != null;
      }

      private AggregateRef findAggregate(DataRef ref) {
         AggregateInfo info = gmerged ? ginfo : getAggregateInfo();
         ColumnRef column = findColumn(ref);
         return column == null ? null : info.getAggregate(column);
      }

      /**
       * Check if the database may type the result of an aggregate as an integer. A result
       * that is a fraction (AVG etc.) or is built on a column known to be decimal or floating
       * point is compared as before.
       */
      private boolean isIntegralResultPossible(AggregateRef aggregate) {
         AggregateFormula formula = aggregate.getFormula();

         if(AggregateFormula.COUNT_ALL.equals(formula) ||
            AggregateFormula.COUNT_DISTINCT.equals(formula))
         {
            return true;
         }

         if(!AggregateFormula.SUM.equals(formula) && !AggregateFormula.SUMSQ.equals(formula) &&
            !AggregateFormula.SUMWT.equals(formula) && !AggregateFormula.MIN.equals(formula) &&
            !AggregateFormula.MAX.equals(formula) ||
            // MAX/MIN of a character column is text
            getCharacterAggregateSqlType(aggregate) != -1)
         {
            return false;
         }

         DataRef secondary = aggregate.getSecondaryColumn();
         return isIntegralSourcePossible(aggregate.getDataRef()) &&
            (secondary == null || isIntegralSourcePossible(secondary));
      }

      private boolean isIntegralSourcePossible(DataRef ref) {
         DataRef column = ref instanceof ColumnRef ? findColumn(ref) : ref;
         int sqlType = getIntegralSourceSqlType(column);

         if(AggregateRef.isIntegralSqlType(sqlType) ||
            sqlType == AggregateRef.UNKNOWN_SQL_TYPE)
         {
            return true;
         }

         // a character type on a summed column is the VARCHAR default that assets saved
         // before Bug #71789 hold, not the type of the column
         return column != null && getBaseAttribute(column) instanceof AttributeRef attr &&
            attr.isSqlTypeSet() && attr.getSqlType() == java.sql.Types.VARCHAR;
      }

      private boolean isRealAggregate(AggregateRef aggregate) {
         AggregateFormula formula = aggregate.getFormula();

         if(!AggregateFormula.SUM.equals(formula) && !AggregateFormula.MIN.equals(formula) &&
            !AggregateFormula.MAX.equals(formula))
         {
            return false;
         }

         DataRef base = getBaseAttribute(aggregate.getDataRef());
         return base instanceof AttributeRef && ((AttributeRef) base).isSqlTypeSet() &&
            ((AttributeRef) base).getSqlType() == java.sql.Types.REAL;
      }

      /**
       * Convert a DataRef to an XExpression.
       */
      @Override
      protected XExpression dataRefToExpression(DataRef ref) {
         ColumnRef column = findColumn(ref);
         AggregateRef aggregate = PreAssetQuery.this.ginfo.getAggregate(column);

         if(aggregate == null) {
            return super.dataRefToExpression(ref);
         }

         String col = getAggregateExpression(aggregate);
         return new XExpression(col, XExpression.EXPRESSION);
      }
   }

   // for 10.1 bc
   private class AttributeFormat2 implements AttributeFormat {
      @Override
      public String format(AttributeRef attr) {
         return format(attr, null);
      }

      public String format(AttributeRef attr, DataRef source) {
         DataRef ref = convertAttributeInExpression(attr, source);

         if(ref instanceof ExpressionRef) {
            return getExpressionColumn((ExpressionRef) ref, this, true);
         }

         attr = (AttributeRef) ref;
         return getAttributeColumn(attr);
      }
   }

   protected boolean isDriversDataCached() {
      if(Drivers.getInstance().isDataCached()) {
         if(Drivers.getInstance().isDesignOnly()) {
            return AssetQuerySandbox.isLiveMode(mode);
         }

         return true;
      }

      return false;
   }

   /**
    * Return false if prefer not to merge processing into sql. This is currently only
    * used by spark cache so the cached data doesn't contain dynamic conditions.
    */
   protected boolean isMergePreferred() {
      // if condition placed by selection-list or range slider, don't push it down if
      // result is cached. otherwise the cached result will not be used on selection change
      if(isDriversDataCached()) {
         if(!isCacheMergeable()) {
            List<String> sqlCols = getAllSQLExpressions();

            // if sql expression exists, they must be pushed down to sql to prevent
            // error (they will fail as js expression). this condition can be removed
            // if we move the selection up like MV transformer.
            if(!sqlCols.isEmpty()) {
               if(getTable().getPreRuntimeConditionList() != null) {
                  LOG.warn("SQL expression defined on table prevented cached data to be used. " +
                              "Consider moving the sql expression to child table, " +
                              "or moving selection list/slider to the table where the expression " +
                              "is defined (or its parents): " + sqlCols);
               }
            }
            else {
               return false;
            }
         }
      }

      return true;
   }

   // get all sql expression (including recursively all parents)
   protected List<String> getAllSQLExpressions() {
      List<String> sqlCols = getSQLExpressions();
      sqlCols.addAll(parentSQLExpressions);
      return sqlCols;
   }

   // Check if merging would cause cached data to not be used.
   private boolean isCacheMergeable() {
      if(getTable().getPreRuntimeConditionList() != null) {
         return false;
      }

      if("true".equals(getTable().getProperty("vs.selection.bound"))) {
         return false;
      }

      String name = getTable().getName();

      if((name.endsWith("_O") || name.startsWith(TableAssembly.TABLE_VS)) &&
         getTable() instanceof MirrorTableAssembly) {
         TableAssembly base = (TableAssembly) ((MirrorTableAssembly) getTable()).getAssembly();

         if(base != null && "true".equals(base.getProperty("vs.selection.bound"))) {
            return false;
         }
      }

      return true;
   }

   protected boolean isSQLite() {
      if(sqlite != null) {
         return sqlite;
      }

      try {
         if(getQuery() instanceof JDBCQuery) {
            sqlite = Util.isSQLite(getQuery().getDataSource());
            return sqlite;
         }
      }
      catch(Exception ignore) {
      }

      sqlite = false;
      return false;
   }

   protected boolean isMergeableDataType(DataRef ref) {
      if(ref instanceof GroupRef) {
         ref = ((GroupRef) ref).getDataRef();
      }

      return !isSQLite() || ref != null &&
         !(XSchema.isDateType(ref.getDataType()) || XSchema.BOOLEAN.equals(ref.getDataType()));
   }

   private static final char[] FIELD = { 'f', 'i', 'e', 'l', 'd' };
   private static final String FIELD2 = "field";
   private static final String PARAMETER = "parameter";
   private static final Pattern PARAMTER_PATTERN = Pattern.compile("\\bparameter\\.");

   protected Catalog catalog; // localization catalog
   protected int mode; // asset query mode
   protected AssetQuerySandbox box; // runtime sandbox
   protected boolean squery; // sub query flag(pre process sub query)
   protected boolean wquery; // sub query in where flag
   protected int squeryop;// sub query operation
   protected boolean stable; // sub table flag(post process sub table)
   protected boolean joinSubTable;
   protected ColumnSelection used; // the used columns
   private boolean hiddenSelected; // a hidden column is in the merged sql selection
   // post sort process might be divided into two parts, the first is
   // processed before group by and having to prepare for them, and the
   // second is processed after group by and having per users' sort will
   protected SortInfo sinfo;
   protected AggregateInfo ginfo;
   protected ColumnSelection gcolumns; // group merged column selection
   protected boolean gmerged; // group merged flag
   protected ConditionList preconds; // pre conditions
   protected ConditionList postconds; // pre conditions
   protected ConditionList rankingconds; // ranking conditions
   protected AttributeFormat format; // attribute format
   protected int level; // query level
   protected boolean plan; // query plan flag
   // list of columns as table::column
   protected List<String> parentSQLExpressions = new ArrayList<>();

   private boolean mergeable; // query mergeable flag
   private boolean merged; // query merged flag
   // true while checking the query as if its memory only conditions were not there (84130)
   private boolean ignoreMemoryOnly;
   private String absorbedKey; // conditions absorbed from the mirrors above (84130)
   private transient IdentityHashMap<UniformSQL, SQLHelper> sqlHelperCache;
   private transient Boolean sqlite;
   private Map<DataRef, ColumnRef> colmap = new HashMap<>(); // optimization
   private Map<Tuple, Object> exprAttrs = new Object2ObjectOpenHashMap<>();
   private final Set<ExpressionRef> mergeableVisiting =
      Collections.newSetFromMap(new IdentityHashMap<>());
   private final Set<ExpressionRef> columnVisiting =
      Collections.newSetFromMap(new IdentityHashMap<>());
   private Map<String, List<AttributeRef>> expr2Attrs = new Object2ObjectOpenHashMap<>();

   private static final Logger LOG = LoggerFactory.getLogger(PreAssetQuery.class);
}
