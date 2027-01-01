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

import inetsoft.graph.aesthetic.CategoricalColorFrame;
import inetsoft.mv.MVManager;
import inetsoft.mv.trans.AbstractTransformer;
import inetsoft.mv.trans.TransformationDescriptor;
import inetsoft.report.TableDataPath;
import inetsoft.report.TableLens;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.filter.Formula;
import inetsoft.report.filter.NoneFormula;
import inetsoft.report.internal.table.TableFormat;
import inetsoft.report.script.viewsheet.CompositeVSAScriptable;
import inetsoft.report.script.viewsheet.VSAScriptable;
import inetsoft.uql.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.schema.XSchema;
import java.math.BigDecimal;
import inetsoft.uql.util.TableLoadException;
import inetsoft.uql.util.XUtil;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.xmla.XMLAUtil;
import inetsoft.util.CancelledException;
import inetsoft.util.MessageException;
import inetsoft.util.Tool;
import inetsoft.util.audit.ExecutionBreakDownRecord;
import inetsoft.util.profile.ProfileUtils;
import inetsoft.util.script.ScriptException;
import inetsoft.util.script.graal.ScriptTimeoutGuard;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.util.StringUtils;

import java.awt.*;
import java.text.DateFormat;
import java.text.Format;
import java.util.List;
import java.util.*;
import java.util.stream.Collectors;

/**
 * AbstractSelectionVSAQuery, the super class of selection viewsheet assembly
 * query.
 *
 * @version 8.5
 * @author InetSoft Technology Corp
 */
public class AbstractSelectionVSAQuery extends VSAQuery implements SelectionVSAQuery {
   /**
    * Create a selection list viewsheet assembly query.
    * @param box the specified viewsheet sandbox.
    * @param vname the specified viewsheet assembly to be processed.
    */
   public AbstractSelectionVSAQuery(ViewsheetSandbox box, String vname) {
      super(box, vname);
   }

   /**
    * Get the table assembly that contains binding info.
    * @param analysis <tt>true</tt> if is for analysis, <tt>false</tt> for
    * runtime.
    */
   private TableAssembly getTableAssembly(boolean analysis) throws Exception {
      Worksheet ws = getWorksheet();

      // worksheet not found?
      if(ws == null) {
         return null;
      }

      SelectionVSAssembly assembly = (SelectionVSAssembly) getAssembly();
      String tname = assembly.getSelectionTableName();

      // not yet defined?
      if(tname == null || tname.length() == 0) {
         return null;
      }

      TableAssembly tassembly = getVSTableAssembly(tname);

      if(tassembly == null) {
         LOG.warn("Table assembly not found: " + tname);
         return null;
      }

      tassembly = box.getBoundTable(tassembly, vname, isDetail());
      normalizeTable(tassembly);
      ws.addAssembly(tassembly);
      DataRef[] refs = assembly.getDataRefs();

      if(tassembly instanceof CubeTableAssembly) {
         SourceInfo sinfo = ((CubeTableAssembly) tassembly).getSourceInfo();
         sortRefsByLevel(refs, sinfo);
         tassembly.setProperty("noEmpty", "false");
      }

      tassembly.setPreRuntimeConditionList(null);
      ColumnSelection columns = tassembly.getColumnSelection(false);
      ColumnSelection columns2 = (ColumnSelection) columns.clone();
      columns.clear();
      SortInfo sinfo = new SortInfo();
      List<DataRef> missing = new ArrayList<>();

      for(DataRef ref : refs) {
         ColumnRef column = findBoundColumn(columns2, (ColumnRef) ref);

         if(column == null) {
            missing.add(ref);
         }
         else {
            column.setVisible(true);
            columns.addAttribute(column);

            if(ref != null) {
               ((ColumnRef) ref).setDataType(column.getDataType());
            }

            SortRef sort = new SortRef(column);
            boolean dim = (ref.getRefType() & DataRef.CUBE_TIME_DIMENSION)
               == DataRef.CUBE_TIME_DIMENSION;
            int order = dim ? XConstants.SORT_NONE : XConstants.SORT_ASC;
            sort.setOrder(order);
            sinfo.addSort(sort);
         }
      }

      // none of the bound columns is in the table (e.g. removed from the worksheet): don't
      // run a query without a bound column, its result depends on the engine (82321)
      if(refs.length > 0 && missing.size() == refs.length) {
         LOG.warn("Column not found in table assembly \"{}\" of {}: {}", tname, vname, missing);
         return null;
      }

      for(int i = 0; i < columns2.getAttributeCount(); i++) {
         ColumnRef column = (ColumnRef) columns2.getAttribute(i);

         if(!columns.containsAttribute(column)) {
            column.setVisible(false);
            columns.addAttribute(column);
         }
      }

      tassembly.setColumnSelection(columns);
      tassembly.setDistinct(true);
      tassembly.setSortInfo(sinfo);

      return tassembly;
   }

   /**
    * Find the table column of a bound ref: by the viewsheet column name first, then by the
    * name and the caption of the bound attribute, as the time slider and calendar do.
    * Also used by the mv TransformationDescriptor to skip a selection whose column is missing.
    */
   public static ColumnRef findBoundColumn(ColumnSelection columns, ColumnRef ref) {
      ColumnRef column = VSUtil.getVSColumnRef(ref);
      column = (ColumnRef) columns.getAttribute(column.getName());
      DataRef dref = ref.getDataRef();

      if(column == null && dref != null) {
         column = (ColumnRef) columns.getAttribute(dref.getName());
      }

      if(column == null && dref instanceof AttributeRef) {
         column = (ColumnRef) columns.getAttribute(((AttributeRef) dref).getCaption());
      }

      return column;
   }

   /**
    * Get the case insensitive set (the MV fold rule, <code>Tool.compare(a, b, false, false)</code>)
    * of the selected strings that no item of a data column spells exactly. An MV folds the case
    * variants of a string into one item, so such a saved selection can only be matched by an
    * item that differs from it in case. Empty when strings compare case sensitively. When the
    * data has two items that differ only in case and a saved selection spells neither, both
    * items match it.
    */
   protected static Set<String> getFoldedSelections(XTable data, int col,
                                                    Collection<?> selections)
   {
      Set<String> orphans = newFoldedSet();

      if(Tool.isCaseSensitive() || selections == null || selections.isEmpty()) {
         return orphans;
      }

      Set<String> exact = new HashSet<>();

      for(Object val : selections) {
         if(val instanceof String) {
            exact.add((String) val);
         }
      }

      for(int r = 1; !exact.isEmpty() && data.moreRows(r); r++) {
         Object obj = data.getObject(r, col);

         if(obj instanceof String) {
            exact.remove(obj);
         }
      }

      orphans.addAll(exact);
      return orphans;
   }

   /**
    * Get the script (or saved range) strings that no item spells exactly, so they can only be
    * matched by an item that differs from them in case (see {@link #getFoldedSelections}). The
    * decision is per string, not per array. Empty when strings compare case sensitively.
    */
   public static Set<String> getFoldedScriptValues(Collection<?> scriptValues,
                                                   Collection<?> itemValues)
   {
      Set<String> orphans = new HashSet<>();

      if(Tool.isCaseSensitive() || scriptValues == null) {
         return orphans;
      }

      for(Object val : scriptValues) {
         if(val instanceof String) {
            orphans.add((String) val);
         }
      }

      if(itemValues != null) {
         for(Object item : itemValues) {
            if(orphans.isEmpty()) {
               break;
            }

            if(item instanceof String) {
               orphans.remove(item);
            }
         }
      }

      return orphans;
   }

   /**
    * Check if an item matches a script string by the case insensitive fallback, i.e. the script
    * string is in the set from {@link #getFoldedScriptValues} and both are strings that are equal
    * by <code>Tool.compare(a, b, false, false)</code>.
    */
   public static boolean matchesFolded(Set<String> folded, Object scriptValue, Object item) {
      return folded != null && !folded.isEmpty() && scriptValue instanceof String &&
         item instanceof String && folded.contains(scriptValue) &&
         Tool.compare((String) scriptValue, (String) item, false, false) == 0;
   }

   /**
    * Collect the values of all the nodes of a selection tree.
    */
   public static Set<Object> getSelectionValues(CompositeSelectionValue cvalue) {
      Set<Object> values = new HashSet<>();

      try {
         new SelectionValueIterator(cvalue) {
            @Override
            protected void visit(SelectionValue val, List<SelectionValue> parents) {
               values.add(val.getValue());
            }
         }.iterate();
      }
      catch(Exception ex) {
         LOG.error("Failed to collect the selection values", ex);
      }

      return values;
   }

   /**
    * Get the case insensitive set of all the strings of the selections (such as the selected
    * paths of a tree), or an empty set when strings compare case sensitively.
    */
   protected static Set<String> getFoldedStrings(Collection<?> selections) {
      Set<String> result = newFoldedSet();

      if(!Tool.isCaseSensitive() && selections != null) {
         for(Object val : selections) {
            if(val instanceof String) {
               result.add((String) val);
            }
         }
      }

      return result;
   }

   /**
    * Check if the folded selections contain a value that is a string.
    */
   protected static boolean containsFolded(Set<String> folded, Object obj) {
      return !folded.isEmpty() && obj instanceof String && folded.contains(obj);
   }

   private static Set<String> newFoldedSet() {
      return new TreeSet<>((a, b) -> Tool.compare(a, b, false, false));
   }

   // check if dynamic (var) condition on table or sub tables
   protected static boolean isDynamicFilter(TableAssembly table, VariableTable vars) {
      TransformationDescriptor desc = new TransformationDescriptor();

      if(AbstractTransformer.isDynamicFilter(desc, table.getPreConditionList(), vars) ||
         AbstractTransformer.isDynamicFilter(desc, table.getPostConditionList(), vars))
      {
         return true;
      }

      // if calendar/rangeSlider is restricted by another selection, don't use the
      // MV meta data (min/max) for range. (60258)
      if(!isEmptyCondition(table.getPreRuntimeConditionList()) ||
         !isEmptyCondition(table.getPostRuntimeConditionList()))
      {
         return true;
      }

      if(table instanceof ComposedTableAssembly) {
         for(TableAssembly tbl : ((ComposedTableAssembly) table).getTableAssemblies(true)) {
            if(isDynamicFilter(tbl, vars)) {
               return true;
            }
         }
      }

      return false;
   }

   private static boolean isEmptyCondition(ConditionListWrapper conds) {
      return conds == null || conds.isEmpty();
   }

   /**
    * Sort the data refs by dimension level.
    */
   protected void sortRefsByLevel(DataRef[] refs, SourceInfo info) {
      if(info == null) {
         return;
      }

      // only selection tree has multiple refs
      XMLAUtil.sortRefsByLevel(refs, info.getPrefix(), info.getSource());
   }

   /**
    * Get the error of a selection which can't be refreshed because a vpm hides a column it is
    * bound to.
    *
    * @param data the data of the selection, or null if there is none.
    *
    * @return the error, or null if no bound column is hidden.
    */
   public HiddenColumnConditionException findHiddenColumn(Object data) throws Exception {
      SelectionVSAssembly assembly = (SelectionVSAssembly) getAssembly();
      DataRef[] refs = assembly.getDataRefs();

      // the data has all of the bound columns
      if(refs == null || data != null &&
         !(data instanceof XTable table && table.getColCount() < refs.length))
      {
         return null;
      }

      for(String tname : assembly.getTableNames()) {
         TableAssembly vsTable = getVSTableAssembly(tname);

         if(vsTable == null || vsTable instanceof CubeTableAssembly) {
            continue;
         }

         for(DataRef ref : refs) {
            if(ref == null) {
               continue;
            }

            // a condition on the column fails if the column is hidden, and is ignored if the
            // column doesn't exist
            TableAssembly table = box.getBoundTable(vsTable, vname, isDetail());
            normalizeTable(table);
            Condition condition = new Condition(ref.getDataType());
            condition.setOperation(XCondition.NULL);
            ConditionList conditions = new ConditionList();
            conditions.append(new ConditionItem((DataRef) ref.clone(), condition, 0));
            table.setPreRuntimeConditionList(conditions);
            table.setMaxRows(1);
            Worksheet ws = getWorksheet();
            Assembly previous = ws.getAssembly(table.getName());
            ws.addAssembly(table);

            try {
               getTableLens(table);
            }
            catch(HiddenColumnConditionException ex) {
               return ex;
            }
            catch(ConfirmException | CancelledException ex) {
               throw ex;
            }
            catch(Exception ex) {
               // not about a hidden column, the refresh of the selection reports it
               LOG.debug("Failed to check the column {} of {}", ref, tname, ex);
            }
            finally {
               // don't leave the table with the check condition in the worksheet
               if(previous == null) {
                  ws.removeAssembly(table.getName());
               }
               else {
                  ws.addAssembly((WSAssembly) previous);
               }
            }
         }
      }

      return null;
   }

   /**
    * Get the data.
    * @return the data of the query.
    */
   @Override
   public Object getData() throws Exception {
      VSAssemblyInfo info = getAssembly().getVSAssemblyInfo();

      // @temp yanie: if script contains binding setting, process script before
      // execute data
      if(info != null && info.getScript() != null && info.isScriptEnabled()) {
         String script = info.getScript();

         if(script.contains("query") || script.contains("fields")) {
            box.executeScriptForExport(getAssembly());
         }
      }

      TableAssembly tassembly = getTableAssembly(false);

      if(tassembly == null) {
         return null;
      }

      SelectionVSAssembly assembly = (SelectionVSAssembly) getAssembly();
      DataRef[] refs = assembly.getDataRefs();

      // optimization, check if we can get the data from meta data. This
      // avoids running a query everytime a selection list is refreshed.
      // If a query takes 1-2 seconds. With 10 selections on a viewsheet,
      // the query time can quickly add up.
      TableMetaData tmeta = box.getTableMetaData(assembly.getName());

      if(tmeta != null) {
         try {
            XTable tbl = tmeta.getColumnTable(assembly.getName(), refs);

            if(tbl != null) {
               return tbl;
            }
         }
         catch(MessageException | ConfirmException e) {
            throw e;
         }
         catch(Exception ex) {
            // handle cancelled query. If failed to get column table
            // from table metadata, get table lens by the query itself
            if(LOG.isDebugEnabled()) {
               LOG.warn("Failed to get column table from meta-data", ex);
            }
            else {
               LOG.warn("Failed to get column table from meta-data: {}", ex.getMessage());
            }
         }
      }

      return getTableLens(tassembly);
   }

   /**
    * {@inheritDoc}
    */
   @Override
   public void refreshSelectionValue(XTable data,
                                     Map<String, Map<String, Collection<Object>>> allSelections,
                                     Map<String, Map<String, Collection<Object>>> appliedSelections,
                                     Map<String, Set<Object>> values,
                                     SelectionMeasureAggregation measureAggregation)
      throws Exception
   {
      // for Feature #26586, add execution breakdown record.

      ProfileUtils.addExecutionBreakDownRecord(getID(),
         ExecutionBreakDownRecord.UI_PROCESSING_CYCLE, args -> {
            checkAndRunCalcFieldMeasureQuery(measureAggregation);
            refreshSelectionValue0(data, allSelections, appliedSelections, values,
                                   measureAggregation);
         });
   }

   /**
    * Refresh the selection value of a selection viewsheet assembly.
    *
    * @param data               the specified data.
    * @param allSelections      all selections including excluded selected values.
    * @param selections         selected values not including excluded values.
    * @param values             the specified associated value map.
    * @param measureAggregation selection measure aggregation.
    */
   protected void refreshSelectionValue0(XTable data,
                                         Map<String, Map<String, Collection<Object>>> allSelections,
                                         Map<String, Map<String, Collection<Object>>> selections,
                                         Map<String, Set<Object>> values,
                                         SelectionMeasureAggregation measureAggregation)
      throws Exception
   {
   }

   /**
    * Refresh the view selection value.
    */
   @Override
   public void refreshViewSelectionValue() throws Exception {
      // for Feature #26586, add execution breakdown record.

      ProfileUtils.addExecutionBreakDownRecord(getID(),
         ExecutionBreakDownRecord.UI_PROCESSING_CYCLE, args -> {
            refreshViewSelectionValue0();
         });

      //refreshViewSelectionValue0();
   }

   /**
    * Refresh the view selection value: run the assembly script, then sort and format the
    * selection values. An ordinary script error does not skip the sort and format step, so
    * a failing script does not leave the values without a format (Bug #82105, #82107); the
    * error is rethrown afterwards so the caller still reports it.
    */
   protected void refreshViewSelectionValue0() throws Exception {
      ScriptException scriptError = null;

      try {
         // a failing script is recorded and tolerated during an export (#76765)
         box.executeScriptForExport(getAssembly());
      }
      catch(ScriptException ex) {
         // a stop (timeout/cancel) or a failed table load ends the refresh now
         ScriptTimeoutGuard.rethrowStop(ex);
         TableLoadException.rethrow(ex);
         scriptError = ex;
      }

      try {
         refreshViewSortAndFormat();
      }
      catch(Exception ex) {
         if(scriptError == null) {
            throw ex;
         }

         scriptError.addSuppressed(ex);
      }

      if(scriptError != null) {
         throw scriptError;
      }
   }

   /**
    * Sort the selection values and apply the cell format to each of them. Called by
    * {@link #refreshViewSelectionValue0()} after the assembly script, even when the script
    * failed.
    */
   protected void refreshViewSortAndFormat() throws Exception {
   }

   /**
    * Evaluate the query hits mv or not.
    */
   @Override
   public boolean hitsMV() throws Exception {
      if(!box.isMVEnabled()) {
         return false;
      }

      SelectionVSAssembly assembly = (SelectionVSAssembly) getAssembly();

      if(assembly == null) {
         return false;
      }

      String tname = assembly.getTableName();
      AssetEntry entry = box.getAssetEntry();
      XPrincipal user = (XPrincipal) box.getUser();
      return MVManager.getManager().findMV(entry, tname, user, null, box.getParentVsIds()) != null;
   }

   /**
    * Refresh the format of a selection value.
    * @param svalue the specified selection value.
    * @param ref the specified data ref.
    * @param vfmt the specified viewsheet format.
    * @param scriptable the specified composite viewsheet assembly scriptable.
    */
   protected final void refreshFormat(SelectionValue svalue, DataRef ref,
                                      VSCompositeFormat vfmt,
                                      CompositeVSAScriptable scriptable,
                                      boolean dynamic, int rtype)
      throws Exception
   {
      if(ref == null || vfmt == null) {
         return;
      }

      Object obj = getSelectionValueData(svalue, ref, rtype);

      // if the format doesn't have dynamic value, no need to make a copy
      if(dynamic) {
         vfmt = vfmt.clone();
         scriptable.setCellValue(obj);

         List<DynamicValue> dvals = vfmt.getDynamicValues();

         for(DynamicValue dval : dvals) {
            box.executeDynamicValue(dval, (VSAScriptable) scriptable);
         }

         vfmt.shrink();
      }

      Format fmt = TableFormat.getFormat(vfmt.getFormat(), vfmt.getFormatExtent(), locale);
      fmt = fmt == null ? svalue.getDefaultFormat() : fmt;

      // format value into a label
      if(fmt == null ||
         (fmt instanceof DateFormat && !(obj instanceof Date)))
      {
         String label = Tool.toString(getSelectionValueData(svalue, ref, rtype));

         if(!"".equals(label.trim())) {
            svalue.setLabel(label);
         }
      }
      else if(obj != null) {
         try {
            String label = null;

            try {
               label = fmt.format(obj);
            }
            catch(NumberFormatException ex) {
               label = Tool.toString(obj);
            }

            svalue.setLabel(label);
         }
         catch(Exception ex) {
            LOG.info("Failed to format label value: " + obj, ex);
         }
      }

      svalue.setFormat(vfmt);
   }

   /**
    * Get selection value data by the data type.
    */
   protected Object getSelectionValueData(SelectionValue svalue, DataRef ref, int rtype) {
      String dtype = ref.getDataType();
      String value = null;

      if((rtype & DataRef.CUBE) == 0) {
         value = svalue.getValue();
      }
      else {
         value = svalue.getOriginalLabel();
      }

      // a whole number above 2^53 of a double column keeps its exact value, so the item
      // 2^53+1 is not labelled 2^53 (83027)
      if(value != null && XSchema.DOUBLE.equals(dtype)) {
         try {
            Object exact = Condition.parseDoubleValue(value.trim());

            if(exact instanceof BigDecimal) {
               return exact;
            }
         }
         catch(NumberFormatException ignore) {
            // not a plain number, convert it as before
         }
      }

      return Tool.getData(dtype, value, true);
   }

   /**
    * Copy parent format to specify value.
    */
   protected void copyUserDefinedFormat(VSFormat fmt, VSCompositeFormat pfmt) {
      // @by: ChrisSpagnoli bug1426141766159 2015-3-17
      // Removed code which (incorrectly) copied *CSS* formatting from pfmt
      // into *User-Defined* formatting in fmt.  Which would override any CSS
      // formatting that should have been applied directly to those elements.

      VSUtil.copyFormat(fmt, pfmt);
   }

   /**
    * Add detail calc to S_ table to runtime hit mv.
    */
   protected final void addCalcToSelectionTable(Worksheet ws) {
      SelectionVSAssembly assembly = (SelectionVSAssembly) getAssembly();
      TableAssembly sassembly =
         (TableAssembly) ws.getAssembly(assembly.getSelectionTableName());

      if(sassembly != null) {
         appendDetailCalcField(sassembly, assembly.getTableName());
      }
   }

   /**
    * Refresh measure format.
    */
   protected void refreshMeasureFormat() {
      VSAssembly assembly = getAssembly();
      FormatInfo finfo = assembly.getFormatInfo();

      for(int i = 0; finfo != null && i < 5; i++) {
         TableDataPath path = SelectionBaseVSAssemblyInfo.getMeasureTextPath(i);
         finfo.getFormat(path, false);
         path = SelectionBaseVSAssemblyInfo.getMeasureBarPath(i);
         initMearsureBarDefaultFormat(path, finfo);
         finfo.getFormat(path, false);
         path = SelectionBaseVSAssemblyInfo.getMeasureNBarPath(i);
         initMearsureNBarDefaultFormat(path, finfo);
         finfo.getFormat(path, false);
      }
   }

   private void initMearsureBarDefaultFormat(TableDataPath tpath, FormatInfo finfo) {
      VSCompositeFormat format = finfo.getFormat(tpath, false);
      VSCompositeFormat objfmt = finfo.getFormat(VSAssemblyInfo.OBJECTPATH);

      if(format == null || objfmt == null) {
         return;
      }

      if(!objfmt.getUserDefinedFormat().isForegroundValueDefined()) {
         format.getDefaultFormat().setForegroundValue(
            CategoricalColorFrame.COLOR_PALETTE.get(0).getRGB() + "");
      }
   }

   private void initMearsureNBarDefaultFormat(TableDataPath tpath, FormatInfo finfo) {
      VSCompositeFormat format = finfo.getFormat(tpath, false);
      VSCompositeFormat objfmt = finfo.getFormat(VSAssemblyInfo.OBJECTPATH);

      if(format == null || objfmt == null) {
         return;
      }

      if(!objfmt.getUserDefinedFormat().isForegroundValueDefined()) {
         format.getDefaultFormat().setForegroundValue(
            SOFT_RED.getRGB() + "");
      }
   }

   /**
    * @param sassembly  the assembly whose tables will be used to find the intersection
    * @param selections the table selections to find the intersection of
    *
    * @return the intersection of the matching table collections in <code>selections</code>
    */
   protected Map<String, Collection<Object>> getColumnMapIntersection(
      SelectionVSAssembly sassembly,
      Map<String, Map<String, Collection<Object>>> selections)
   {
      final HashMap<String, Collection<Object>> columnMap = new HashMap<>();

      final List<Map<String, Collection<Object>>> columnMaps = sassembly.getTableNames().stream()
         .map(selections::get)
         .filter(Objects::nonNull)
         .collect(Collectors.toList());

      if(columnMaps.size() > 0) {
         final Map<String, Collection<Object>> firstMap = columnMaps.get(0);
         final HashSet<String> columns = new HashSet<>(firstMap.keySet());

         columnMaps.stream()
            .skip(1) // skip first map
            .map(Map::keySet)
            .forEach(columns::retainAll); // keep mutual columns

         for(String col : columns) {
            final Collection<Object> selectionValues = firstMap.get(col);
            final Collection<Object> newValues;

            if(selectionValues instanceof CubeSelectionSet) {
               newValues = new CubeSelectionSet(selectionValues);
            }
            else if(selectionValues instanceof SelectionSet) {
               newValues = new SelectionSet(selectionValues);
            }
            else if(selectionValues instanceof Vector) {
               newValues = new Vector<>(selectionValues);
            }
            else if(selectionValues instanceof List) {
               newValues = new ArrayList<>(selectionValues);
            }
            else {
               newValues = new HashSet<>(selectionValues);
            }

            columnMaps.stream()
               .skip(1)
               .map((map) -> map.get(col))
               .forEach(newValues::retainAll); // keep mutual values

            if(!newValues.isEmpty()) {
               columnMap.put(col, newValues);
            }
         }
      }

      return columnMap;
   }

   /**
    * Sync the selection states in the assembly and the applied selection maps.
    */
   protected void syncSelections(SelectionVSAssembly assembly,
                                 Map<String, Map<String, Collection<Object>>> selections,
                                 boolean applied)
   {
      assembly.getSelection(selections, applied);

      for(String tableName : assembly.getTableNames()) {
         final Map<String, Collection<Object>> tableAppliedSelections = selections.get(tableName);

         if(tableAppliedSelections != null) {
            tableAppliedSelections.values().removeIf(Collection::isEmpty);
         }
      }
   }

   /**
    * Check if this refresh runs on the Use Metadata placeholder data of a design-time
    * viewsheet. The data then holds placeholder rows instead of the real values, so it
    * must only change what is displayed, never the persistent selection state: the state
    * is also the input of the next refresh, and rebuilding it from placeholder rows would
    * drop the user's selection for good once Use Metadata is turned off (Bug #80814).
    */
   protected boolean isMetadataDesignMode() {
      return box.getMode() != RuntimeViewsheet.VIEWSHEET_RUNTIME_MODE &&
         getViewsheet().getViewsheetInfo().isMetadata();
   }

   /**
    * Get the sorting type for the selection list.
    */
   protected int getSortType(SelectionBaseVSAssemblyInfo info) {
      return VSUtil.getSortType(info);
   }

   /**
    * Get column value from calculate ref.
    */
   private String getColumnValue(CalculateRef calculateRef) {
      if(calculateRef == null) {
         return "";
      }

      String columnValue = calculateRef.getName();
      String attribute = calculateRef.getAttribute();

      if(attribute != null) {
         String entity = calculateRef.getEntity();
         columnValue = (entity != null ?  entity + "." : "") + attribute;
      }

      return columnValue;
   }

   /**
    * Check if a calc field is selected as the measure for this selection assembly and if so then
    * run the calc field query in order to get the values for the measure
    */
   private void checkAndRunCalcFieldMeasureQuery(SelectionMeasureAggregation measureAggregation)
      throws Exception
   {
      Viewsheet vs = box.getViewsheet().clone();
      // Run against a private view of the sandbox rather than installing the clone into the
      // shared one. box.setViewsheet(clone) publishes it to every thread, so two overlapping
      // requests swap each other's clone and restore the wrong one -- nothing serializes them and
      // the nested crosstab query below drops the sandbox lock entirely. See
      // ViewsheetSandbox.createTemporaryBox().
      ViewsheetSandbox tempBox = box.createTemporaryBox(vs);

      try {
         // resolve from the clone, not via getAssembly(), which goes through box and so returns
         // the live assembly. Everything else here -- the crosstab, dimRefs, cinfo -- is built
         // from the clone, and getDataRefs() is re-read on every iteration while the nested query
         // drops the sandbox lock, so reading the live one could mix a mutated ref array into a
         // snapshot-built crosstab. The old swap got this for free: box.getViewsheet() *was* the
         // clone by this point.
         AbstractSelectionVSAssembly assembly = (AbstractSelectionVSAssembly) vs.getAssembly(vname);

         if(assembly == null) {
            return;
         }

         // Namespace this invocation's temp crosstabs. The name used to derive only from the
         // selection assembly, so two overlapping requests for the same selection list produced
         // the same name -- which meant they shared one QueryManager (qmgrs is keyed by name, so
         // either request's cancel killed both) and one activeTempAssemblies guard (whichever
         // finished first unregistered it while the other was still running). Same reasoning as
         // CalcTableVSAQuery for bug #76614.
         long invocationId = CalcTableVSAQuery.nextInvocationId();
         int tempCrosstabCount = 0;

         for(String btable : assembly.getTableNames()) {
            CalculateRef calc = vs.getCalcField(btable, assembly.getMeasure());

            // no calc as measure then don't need to do anything
            if(calc == null || calc.isBaseOnDetail()) {
               continue;
            }

            VSAggregateRef vsAggregateRef = new VSAggregateRef();

            if((calc.getRefType() & DataRef.AGG_CALC) == DataRef.AGG_CALC) {
               vsAggregateRef.setDataRef(calc);
               vsAggregateRef.setColumnValue(calc.getName());
               vsAggregateRef.setRefType(calc.getRefType());
            }
            else {
               vsAggregateRef.setDataRef(calc);
               vsAggregateRef.setColumnValue(getColumnValue(calc));
               vsAggregateRef.setFormulaValue(assembly.getFormula());
               vsAggregateRef.setRefType(calc.getRefType());
            }

            List<VSDimensionRef> dimRefs = new ArrayList<>();

            // need to run a separate query for every data ref
            for(DataRef ref : assembly.getDataRefs()) {
               VSDimensionRef vsDimensionRef = createMeasureDimensionRef(ref);
               dimRefs.add(vsDimensionRef);

               VSCrosstabInfo cinfo = new VSCrosstabInfo();
               cinfo.setDesignAggregates(new DataRef[]{ vsAggregateRef });
               cinfo.setDesignRowHeaders(dimRefs.toArray(new DataRef[0]));

               // always invisible crosstab
               CrosstabVSAssembly crosstab = new CrosstabVSAssembly(
                  vs,
                  CalcTableVSAQuery.getTempCrosstabName(assembly.getName(), invocationId,
                                                        tempCrosstabCount++)) {
                  @Override
                  protected VSAssemblyInfo createInfo() {
                     return new CrosstabVSAssemblyInfo() {
                        @Override
                        public boolean isVisible(boolean print) {
                           return false;
                        }
                     };
                  }

                  @Override
                  public AssemblyRef[] getDependedWSAssemblies() {
                     return assembly.getDependedWSAssemblies();
                  }

                  @Override
                  public boolean isVisible() {
                     return false;
                  }

                  @Override
                  public boolean isAggregateTopN() {
                     return true;
                  }

                  @Override
                  public boolean supportPeriod() {
                     return false;
                  }
               };

               // get the source info from selection list
               SourceInfo sourceInfo = new SourceInfo();
               sourceInfo.setType(SourceInfo.MODEL);
               sourceInfo.setSource(btable);

               crosstab.setSourceInfo(sourceInfo);
               crosstab.setVSCrosstabInfo(cinfo);

               try {
                  vs.removeAssembly(crosstab.getName(), false);
                  vs.addAssembly(crosstab, false, false);
                  // the crosstab exists only in this query's clone, so tell the shared sandbox
                  // not to prune (and cancel) its QueryManager while the query is running
                  tempBox.beginTempAssembly(crosstab.getName());

                  // clear the selections of selection assemblies with the same data ref including
                  // this assembly so that we get the measures for all the values
                  for(Assembly vsAssembly : vs.getAssemblies()) {
                     if(vsAssembly instanceof AssociatedSelectionVSAssembly) {
                        AssociatedSelectionVSAssembly selectionVSAssembly = (AssociatedSelectionVSAssembly) vsAssembly;
                        DataRef[] selectedRefs = selectionVSAssembly.getDataRefs();

                        if(selectedRefs != null && selectedRefs.length > 0 &&
                           selectedRefs[0].equals(assembly.getDataRefs()[0]))
                        {
                           selectionVSAssembly.resetSelection();
                        }
                     }
                     else if(vsAssembly instanceof CrosstabVSAssembly) {
                        CrosstabVSAssembly cross = (CrosstabVSAssembly) vsAssembly;
                        ((CrosstabVSAssemblyInfo) cross.getInfo()).setDrillFilterInfo(
                           new DrillFilterInfo());
                     }
                     else if(vsAssembly instanceof ChartVSAssembly) {
                        ChartVSAssembly chart = (ChartVSAssembly) vsAssembly;
                        ((ChartVSAssemblyInfo) chart.getInfo()).setDrillFilterInfo(
                           new DrillFilterInfo());
                     }
                  }

                  // to make sure that the correct conditions are applied when executing the query
                  tempBox.refreshRuntimeConditionList(btable, false, new HashSet<>());
                  // generate runtime aggregates and row headers
                  tempBox.updateAssembly(crosstab.getName());

                  CrosstabVSAQuery cquery = new CrosstabVSAQuery(tempBox, crosstab.getName(), false);
                  TableLens lens = cquery.getTableLens(false);

                  if(lens != null) {
                     final Map<SelectionSet.Tuple, Formula> formulaMap =
                        measureAggregation.getFormulas();
                     int row = 1;
                     final Set<SelectionSet.Tuple> seenKeys = new HashSet<>();

                     while(lens.moreRows(row)) {
                        Object[] values = new Object[dimRefs.size()];

                        for(int i = 0; i < dimRefs.size(); i++) {
                           values[i] = lens.getObject(row, i);

                           if(StringUtils.isEmpty(values[i])) {
                              values[i] = null;
                           }

                           values[i] = SelectionSet.normalize(
                              toMeasureKey(values[i], dimRefs.get(i).getDataType()));
                        }

                        SelectionSet.Tuple setval = new SelectionSet.Tuple(values, dimRefs.size());
                        Formula formula = formulaMap.get(setval);

                        if(formula == null) {
                           formula = new NoneFormula();
                           formulaMap.put(setval, formula);
                        }

                        if(!seenKeys.add(setval)) {
                           // NoneFormula keeps the last value, so a second row of the same key
                           // (the query grouped finer than the selection item) is not combined
                           LOG.debug("Calc field measure query of {} returned more than one" +
                                    " row for a selection item", vname);
                        }

                        formula.addValue(lens.getObject(row, dimRefs.size()));
                        row++;
                     }
                  }
               }
               finally {
                  tempBox.endTempAssembly(crosstab.getName());
                  vs.removeAssembly(crosstab.getName(), false);
               }
            }
         }

         // update bounds once we get all the values
         measureAggregation.updateBounds();
      }
      finally {
         box.releaseTemporaryBox(tempBox);
      }
   }

   /**
    * Create the row header of the measure query for a selection data ref. The measure of a
    * selection item is keyed by SelectionSet.normalize, which stands a TIME value for its second,
    * so a TIME column is grouped to the second as well. Grouped at full precision, the rows of
    * one second come back separately (a pushed down GROUP BY does not merge them) and the fold
    * into the one NoneFormula per item keeps only the last of them. SECOND_DATE_GROUP is the
    * truncate-to-the-second level (hh:mm:ss), not the second-of-minute part.
    */
   static VSDimensionRef createMeasureDimensionRef(DataRef ref) {
      VSDimensionRef vsDimensionRef = new VSDimensionRef();
      vsDimensionRef.setDataRef(ref);
      vsDimensionRef.setGroupColumnValue(ref.getName());
      vsDimensionRef.setDataType(ref.getDataType());
      // a TIME_INSTANT item is one second as well (see SelectionSet.normalize)
      vsDimensionRef.setDateLevel(XSchema.TIME.equals(ref.getDataType()) ||
                                     XSchema.TIME_INSTANT.equals(ref.getDataType()) ?
                                     DateRangeRef.SECOND_INTERVAL : DateRangeRef.NONE);
      return vsDimensionRef;
   }

   /**
    * The group value of a TIME dimension grouped to the second is a time of the day. Databases
    * without a time-only second function (e.g. SQL Server, Sybase) return the group as a
    * datetime (1900-01-01 hh:mm:ss), which would not match the java.sql.Time item key, so
    * it is converted back to the time of the day.
    */
   static Object toMeasureKey(Object value, String dataType) {
      if(XSchema.TIME.equals(dataType) && value instanceof Date &&
         !(value instanceof java.sql.Time))
      {
         Calendar cal = Calendar.getInstance();
         cal.setTime((Date) value);
         return new java.sql.Time(cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE),
                                  cal.get(Calendar.SECOND));
      }

      return value;
   }

   private static final Color SOFT_RED = new Color(0xFF4040);
   private static final Logger LOG = LoggerFactory.getLogger(AbstractSelectionVSAQuery.class);
}
