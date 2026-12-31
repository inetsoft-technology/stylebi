/*
 * This file is part of StyleBI.
 * Copyright (C) 2026  InetSoft Technology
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

import inetsoft.mv.MVExecutionException;
import inetsoft.mv.MVTransformer;
import inetsoft.report.TableFilter;
import inetsoft.report.TableLens;
import inetsoft.report.composition.WorksheetWrapper;
import inetsoft.report.internal.Util;
import inetsoft.report.internal.XNodeMetaTable;
import inetsoft.report.lens.TextSizeLimitTableLens;
import inetsoft.uql.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.AssetUtil;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.util.QueryManager;
import inetsoft.uql.util.TableLoadException;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.DatePeriod;
import inetsoft.uql.viewsheet.internal.VSUtil;
import inetsoft.uql.viewsheet.internal.kpicard.DateSpan;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCard;
import inetsoft.uql.viewsheet.internal.kpicard.KpiPeriods;
import inetsoft.util.*;
import inetsoft.util.script.graal.ScriptTimeoutGuard;
import inetsoft.util.swap.DataUnavailable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.LocalDateTime;
import java.util.*;

/**
 * One table read of a KPI card with conditions of its own on the selections and on the dates. The
 * author's, the worksheet's and the security conditions apply as they do to any output. It runs
 * on private copies of the worksheet table, so nothing that other objects use changes.
 * <p>
 * The reads of one card run one after the other.
 */
class KpiTableQuery extends OutputVSAQuery {
   /**
    * @param output     the output whose table and measure are read. It may be a copy with another
    *                   binding or other conditions, and takes the format and the drill of the value.
    * @param selections the conditions of the selections on the table, null for none.
    */
   KpiTableQuery(ViewsheetSandbox box, OutputVSAssembly output, ConditionList selections) {
      super(box, output.getName());
      this.output = output;
      this.selections = selections;
   }

   /**
    * Get a copy of an output that reads another column.
    *
    * @param table the worksheet table of the column. The conditions of the output are kept only if
    *              it is the output's own.
    */
   static OutputVSAssembly bind(OutputVSAssembly output, String table, ColumnRef column,
                                String formula)
   {
      OutputVSAssembly copy = (OutputVSAssembly) output.clone();
      ScalarBindingInfo old = output.getScalarBindingInfo();
      ScalarBindingInfo binding = new ScalarBindingInfo();

      if(old != null) {
         binding.setType(old.getType());
      }

      binding.setTableName(table);
      binding.setColumnValue(column.getName());
      binding.setColumn(column);
      binding.setAggregateValue(formula);
      binding.changeColumnType(formula, column.getDataType());
      copy.setScalarBindingInfo(binding);

      if(old == null || !Objects.equals(table, old.getTableName())) {
         copy.setPreConditionList(null);
         copy.setTipConditionList(null);
      }

      return copy;
   }

   /**
    * Get a binding with values of its own, which a clone shares with the binding it is made of.
    */
   static ScalarBindingInfo copy(ScalarBindingInfo binding) {
      ScalarBindingInfo copy = new ScalarBindingInfo();
      copy.setType(binding.getType());
      copy.setTableName(binding.getTableName());
      copy.setColumn(binding.getColumn());
      copy.setColumnType(binding.getColumnType());
      copy.setScale(binding.getScale());
      List<DynamicValue> values = copy.getDynamicValues();

      for(int i = 0; i < values.size(); i++) {
         DynamicValue value = binding.getDynamicValues().get(i);
         values.get(i).setDValue(value.getDValue());
         values.get(i).setRValue(value.getRValue());
      }

      return copy;
   }

   /**
    * Limit the rows to the dates of the periods.
    */
   KpiTableQuery during(ColumnRef date, DateSpan... periods) {
      this.date = date;
      this.periods = List.of(periods);
      return this;
   }

   /**
    * Group the rows by the unit of their date.
    */
   KpiTableQuery groupBy(ColumnRef date, KpiCard.Period unit) {
      this.date = date;
      this.unit = unit;
      return this;
   }

   /**
    * Group the rows by the two periods, which have days between them.
    */
   KpiTableQuery groupByPeriods() {
      if(periods.size() != 2) {
         throw new IllegalStateException("Two periods expected: " + periods);
      }

      DateSpan first = periods.get(0).start().isBefore(periods.get(1).start()) ?
         periods.get(0) : periods.get(1);
      DateSpan last = first == periods.get(0) ? periods.get(1) : periods.get(0);

      // a group includes its end
      if(!first.end().isBefore(last.start())) {
         throw new IllegalArgumentException("No days between the periods: " + periods);
      }

      byPeriod = true;
      // a distinct count grouped this way finds nothing in a materialized view
      baseTable = true;
      return this;
   }

   /**
    * Read the base table, not a materialized view.
    */
   KpiTableQuery onBaseTable(boolean base) {
      baseTable = baseTable || base;
      return this;
   }

   /**
    * Leave out brushing, data tip and drill conditions.
    */
   KpiTableQuery withoutViewerFilters() {
      viewerFilters = false;
      return this;
   }

   /**
    * Read the table that all outputs share, with the conditions it has now. A cube's conditions
    * aren't read apart.
    */
   KpiTableQuery ofSharedTable() {
      sharedTable = true;
      return this;
   }

   /**
    * Warn the viewer if a row limit is reached, as the query of any output does.
    */
   KpiTableQuery warnOfLimit() {
      warnOfLimit = true;
      return this;
   }

   /**
    * Track the query by another name than the output's, so that it neither cancels the queries of
    * the output nor is cancelled by them.
    */
   KpiTableQuery trackAs(String name) {
      queryName = name;
      return this;
   }

   /**
    * Read at most this number of rows.
    */
   KpiTableQuery limitRows(int rows) {
      maxRows = rows;
      return this;
   }

   /**
    * Cancel the running queries of the output, as the first read of a refresh does.
    */
   KpiTableQuery cancelRunning() {
      cancelRunning = true;
      return this;
   }

   /**
    * Run the query and load its rows. If a materialized view can't answer it, the base table does,
    * and the view isn't created again.
    *
    * @throws CancelledException if the query was cancelled, it has no result then.
    */
   KpiTableQuery read() throws Exception {
      try {
         load();
      }
      catch(Exception ex) {
         rethrowTransient(ex);

         // a cancelled statement can end in any error
         if(isFetchCancelled()) {
            throw new CancelledException(ex);
         }

         if(baseTable || !isMVFailure(ex)) {
            throw ex;
         }

         LOG.debug("The materialized view can't answer a query of {}, read the table", vname, ex);
         baseTable = true;
         load();
      }

      return this;
   }

   /**
    * Rethrow a failure that says nothing about the data: a confirmation, a lost lock, a cancel, a
    * stopped script, data that isn't available or a table that failed to load for a reader that
    * has to fail. Every catch around a read of a card calls it.
    */
   static void rethrowTransient(Exception ex) throws Exception {
      Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());

      for(Throwable t = ex; t != null && seen.add(t); t = t.getCause()) {
         if(t instanceof ConfirmException || t instanceof LockRestoreException ||
            t instanceof CancelledException)
         {
            throw (RuntimeException) t;
         }
      }

      if(ScriptTimeoutGuard.isStop(ex)) {
         throw ex;
      }

      DataUnavailable.rethrow(ex);
      TableLoadException.rethrow(ex);
   }

   private static boolean isMVFailure(Throwable ex) {
      Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());

      for(Throwable t = ex; t != null && seen.add(t); t = t.getCause()) {
         if(t instanceof MVExecutionException) {
            return true;
         }
      }

      return false;
   }

   private void load() throws Exception {
      worksheet = null;
      lens = null;
      cut = false;
      Boolean cancel = Q_CANCEL.get();

      if(!cancelRunning) {
         Q_CANCEL.set(Boolean.FALSE);
      }

      TableLens table;

      try {
         TableAssembly assembly = getTableAssembly(false);

         if(assembly == null) {
            return;
         }

         if(baseTable) {
            MVTransformer.removeMV(assembly);
         }

         if(maxRows > 0) {
            assembly.setMaxRows(maxRows);
         }

         table = getTableLens(assembly);

         if(table != null) {
            table.moreRows(XTable.EOT);
         }
      }
      finally {
         if(cancel == null) {
            Q_CANCEL.remove();
         }
         else {
            Q_CANCEL.set(cancel);
         }
      }

      Exception failure = table == null ? null : AssetDataCache.getLoadException(table);

      // a cancelled read ends early or without a table, and without an error
      if(isFetchCancelled() ||
         failure == null && table != null && AssetDataCache.isCancelled(table))
      {
         throw new CancelledException("Query cancelled: " + vname);
      }

      if(failure != null) {
         throw failure;
      }

      if(table == null) {
         return;
      }

      // in place of a failed query, also of a joined one
      List<XTable> samples = new ArrayList<>();
      Util.listNestedTable(table, XNodeMetaTable.class, samples);

      for(XTable sample : samples) {
         if(((XNodeMetaTable) sample).isFailedQueryDefault()) {
            String message = ((XNodeMetaTable) sample).getFailedQueryMessage();
            throw new IllegalStateException(message == null ? "Query failed: " + vname : message);
         }
      }

      if(AssetDataCache.isStopped(table)) {
         throw new IllegalStateException("A formula of the table was stopped: " + vname);
      }

      if(warnOfLimit) {
         checkMaxRowLimit(table);
      }

      cut = isCut(table);
      lens = new TextSizeLimitTableLens(table, Util.getOrganizationMaxCellSize());
   }

   private static boolean isCut(TableLens table) {
      if(DateComparisonPeriodValues.isCut(table)) {
         return true;
      }

      Map<?, ?> hints = Util.getHintBasedMaxRow(table);

      if(hints == null || !(hints.get(Util.HINT_MAX_ROW_KEY) instanceof Integer limit) ||
         limit <= 0)
      {
         return false;
      }

      // the rows that a total without groups is made of
      for(TableLens lens = table; lens instanceof TableFilter filter; lens = filter.getTable()) {
         TableLens base = filter.getTable();

         if(base != null && base.moreRows(base.getHeaderRowCount() + limit - 1)) {
            return true;
         }
      }

      return false;
   }

   /**
    * Get the rows, null if the output isn't bound.
    */
   TableLens getTable() {
      return lens;
   }

   /**
    * Check if a row limit is known to have left out rows, the values are then unreliable.
    */
   boolean isCut() {
      return cut;
   }

   /**
    * Check if a row limit applies. Below a condition or a total it may have left out rows without
    * the result telling.
    */
   boolean isLimited() {
      Map<?, ?> hints = lens == null ? null : Util.getHintBasedMaxRow(lens);
      // a join in memory doesn't pass the hints on
      return cut || hints != null && !hints.isEmpty();
   }

   /**
    * Check if the base table was read, also instead of a materialized view that failed. The later
    * reads of the card should then read it too.
    */
   boolean isBaseTable() {
      return baseTable;
   }

   /**
    * Get the output that this query reads, with the format and the drill of the last value got.
    */
   OutputVSAssembly getOutput() {
      return output;
   }

   /**
    * Get the value of a query that isn't grouped, null if there are no rows.
    */
   Object getValue() {
      return lens == null || !lens.moreRows(lens.getHeaderRowCount()) ? null :
         getValue(lens.getRowCount() - 1);
   }

   /**
    * Get the value of the first row, null if there are no rows.
    */
   Object getFirstValue() {
      return lens == null || !lens.moreRows(lens.getHeaderRowCount()) ? null :
         getValue(lens.getHeaderRowCount());
   }

   /**
    * Get the value of a period, null if it has no rows.
    */
   Object getValue(DateSpan period) {
      return getValue(byPeriod ? getPeriodNames().get(periods.indexOf(period)) :
         KpiPeriods.unitOf(period.start(), unit, KpiFilterDates.getWeekStart()).start());
   }

   /**
    * Get the values of the units with these starts, null for a unit without rows.
    */
   List<Object> getValues(List<LocalDateTime> starts) {
      List<Object> values = new ArrayList<>();
      starts.forEach(start -> values.add(getValue(start)));
      return values;
   }

   private Object getValue(Object group) {
      int col = findGroupColumn();

      for(int r = col < 0 ? 0 : lens.getHeaderRowCount(); col >= 0 && lens.moreRows(r); r++) {
         Object key = lens.getObject(r, col);

         if(group.equals(key instanceof Date value ? KpiFilterDates.toLocal(value) : key)) {
            return getValue(r);
         }
      }

      return null;
   }

   private Object getValue(int row) {
      ColumnRef column = (ColumnRef) output.getScalarBindingInfo().getColumn();
      int col = AssetUtil.findColumn(lens, column);
      return col < 0 ? null : readValue(lens, row, col);
   }

   private int findGroupColumn() {
      for(int i = 0; lens != null && i < lens.getColCount(); i++) {
         if(groupName != null && groupName.equals(lens.getObject(0, i))) {
            return i;
         }
      }

      return -1;
   }

   @Override
   protected VSAssembly getAssembly() {
      return output;
   }

   @Override
   protected QueryManager getQueryManager() {
      return queryName == null ? super.getQueryManager() : box.getQueryManager(queryName);
   }

   /**
    * Get a private worksheet whose copy of the table has the conditions of this query.
    */
   @Override
   protected Worksheet getWorksheet() {
      if(sharedTable) {
         return super.getWorksheet();
      }

      if(worksheet == null && box.getWorksheet() != null) {
         // lists only its own copies, a condition is else set in a subquery of a shared table
         worksheet = new WorksheetWrapper(box.getWorksheet());
         String table = output.getTableName();

         if(table != null && worksheet.getAssembly(table) instanceof AbstractTableAssembly base) {
            box.setRuntimeConditionList(worksheet, base, table,
                                        selections == null ? null : selections.clone(), null);
         }
      }

      return worksheet;
   }

   @Override
   protected TableAssembly getVSTableAssembly(String name) {
      TableAssembly table = super.getVSTableAssembly(name);

      if(table != null && !periods.isEmpty()) {
         table.setPreRuntimeConditionList(
            VSUtil.normalizeConditionList(table.getColumnSelection(false), createDateConditions()));
      }

      return table;
   }

   private ConditionList createDateConditions() {
      ConditionList list = new ConditionList();
      int level = periods.size() > 1 ? 1 : 0;

      for(DateSpan period : periods) {
         if(!list.isEmpty()) {
            list.append(new JunctionOperator(JunctionOperator.OR, 0));
         }

         Condition from = new Condition(date.getDataType());
         from.setOperation(XCondition.GREATER_THAN);
         from.setEqual(true);
         from.addValue(KpiFilterDates.toValue(period.start(), date.getDataType()));
         list.append(new ConditionItem(date, from, level));
         list.append(new JunctionOperator(JunctionOperator.AND, level));

         Condition to = new Condition(date.getDataType());
         to.setOperation(XCondition.LESS_THAN);
         to.addValue(KpiFilterDates.toValue(period.end(), date.getDataType()));
         list.append(new ConditionItem(date, to, level));
      }

      return list;
   }

   @Override
   protected TableAssembly bindTable(TableAssembly table) throws Exception {
      return box.getBoundTable(table, vname, "", null, output.getTableName(),
                               output.getPreConditionList());
   }

   @Override
   protected void setSharedCondition(ChartVSAssembly chart, TableAssembly table) {
      if(viewerFilters) {
         super.setSharedCondition(chart, table);
      }
   }

   @Override
   protected void addGroups(TableAssembly table, AggregateInfo info) {
      if(unit == null && !byPeriod) {
         return;
      }

      ColumnSelection columns = table.getColumnSelection(false);

      if(!(columns.getAttribute(date.getName()) instanceof ColumnRef base)) {
         throw new ColumnNotFoundException("Column not found: " + date.getName());
      }

      groupName = GROUP;

      while(columns.getAttribute(groupName) != null) {
         groupName += "_";
      }

      ColumnRef column;
      int level = 0;

      if(byPeriod) {
         DCNamedGroupInfo groups = new DCNamedGroupInfo();
         groups.setDataRef(base.getDataRef());
         List<String> names = getPeriodNames();

         for(int i = 0; i < names.size(); i++) {
            groups.addGroupName(names.get(i));
            groups.setGroupValue(names.get(i), new ArrayList<>(List.of(
               KpiFilterDates.toValue(periods.get(i).start(), date.getDataType()),
               KpiFilterDates.toValue(periods.get(i).end(), date.getDataType()))));
         }

         NamedRangeRef range = new NamedRangeRef(groupName, base.getDataRef());
         range.setBaseDataType(base.getDataType());
         range.setDataType(XSchema.STRING);
         range.setNamedGroupInfo(groups);
         column = new ColumnRef(range);
         column.setDataType(XSchema.STRING);
      }
      else {
         level = switch(unit) {
            case DAY -> DateRangeRef.DAY_INTERVAL;
            case WEEK -> DateRangeRef.WEEK_INTERVAL;
            case MONTH -> DateRangeRef.MONTH_INTERVAL;
            case QUARTER -> DateRangeRef.QUARTER_INTERVAL;
            case YEAR -> DateRangeRef.YEAR_INTERVAL;
         };
         DateRangeRef range = new DateRangeRef(groupName, base.getDataRef(), level);
         range.setOriginalType(base.getDataType());
         column = new ColumnRef(range);
         column.setDataType(range.getDataType());
      }

      columns.addAttribute(column);
      GroupRef group = new GroupRef(column);

      if(!byPeriod) {
         group.setDateGroup(level);
      }

      info.addGroup(group);
      table.setAggregateInfo(info);
      table.resetColumnSelection();
   }

   /**
    * Get the names that the groups of the periods have in the result.
    */
   private List<String> getPeriodNames() {
      return DCNamedGroupInfo.getCustomPeriodLabels(periods.stream().map(period -> new DatePeriod(
         KpiFilterDates.toValue(period.start(), XSchema.TIME_INSTANT),
         KpiFilterDates.toValue(period.end(), XSchema.TIME_INSTANT))).toList());
   }

   private static final String GROUP = "kpi_period";
   private static final Logger LOG = LoggerFactory.getLogger(KpiTableQuery.class);

   private final OutputVSAssembly output;
   private final ConditionList selections;
   private ColumnRef date;
   private List<DateSpan> periods = List.of();
   private KpiCard.Period unit;
   private boolean byPeriod;
   private boolean baseTable;
   private boolean viewerFilters = true;
   private boolean cancelRunning;
   private boolean sharedTable;
   private boolean warnOfLimit;
   private String queryName;
   private int maxRows;
   private WorksheetWrapper worksheet;
   private String groupName;
   private TableLens lens;
   private boolean cut;
}
