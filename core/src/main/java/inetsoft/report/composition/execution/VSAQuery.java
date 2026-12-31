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

import inetsoft.analytic.composition.event.VSEventUtil;
import inetsoft.report.CellBindingInfo;
import inetsoft.report.TableCellBinding;
import inetsoft.report.TableLayout;
import inetsoft.report.TableLayout.TableCellBindingInfo;
import inetsoft.report.TableLens;
import inetsoft.report.composition.WorksheetService;
import inetsoft.report.composition.WorksheetWrapper;
import inetsoft.report.internal.XNodeMetaTable;
import inetsoft.report.internal.binding.BindingTool;
import inetsoft.report.lens.MaxRowsTableLens;
import inetsoft.sree.SreeEnv;
import inetsoft.uql.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.AssetUtil;
import inetsoft.uql.asset.internal.ConditionUtil;
import inetsoft.uql.erm.*;
import inetsoft.uql.jdbc.JDBCQueryFilter;
import inetsoft.uql.schema.UserVariable;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.util.*;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.GraphTypes;
import inetsoft.uql.viewsheet.graph.VSChartInfo;
import inetsoft.uql.viewsheet.internal.DateComparisonUtil;
import inetsoft.uql.viewsheet.internal.NamedGroupConditionUtil;
import inetsoft.uql.viewsheet.internal.VSUtil;
import inetsoft.util.*;
import inetsoft.util.log.LogLevel;
import inetsoft.util.script.FormulaContext;
import inetsoft.util.script.ScriptEnv;
import inetsoft.util.script.ScriptException;
import inetsoft.util.script.ScriptStateLint;
import inetsoft.util.script.graal.ScriptScope;
import inetsoft.util.script.graal.ScriptTimeoutGuard;
import inetsoft.util.swap.DataUnavailable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.text.Format;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * VSAQuery, the viewsheet assembly query.
 *
 * @version 8.5
 * @author InetSoft Technology Corp
 */
public abstract class VSAQuery {
   /**
    * Create the associated viewsheet assembly query.
    * @param box the specified viewsheet sandbox as the context.
    * @param assembly the specified viewsheet assembly.
    * @param type result type defined in DataMap.
    * @return the created viewsheet assembly query.
    */
   public static VSAQuery createVSAQuery(ViewsheetSandbox box, VSAssembly assembly, int type)
      throws Exception
   {
      boolean detail = (type & DataMap.DETAIL) != 0;

      if(assembly instanceof TextVSAssembly text && type == DataMap.CARD) {
         return new KpiCardVSAQuery(box, text);
      }
      else if(assembly instanceof OutputVSAssembly) {
         return new OutputVSAQuery(box, assembly.getName());
      }
      else if(assembly instanceof InputVSAssembly) {
         return new InputVSAQuery(box, assembly.getName());
      }
      else if(assembly instanceof EmbeddedTableVSAssembly) {
         return new EmbeddedTableVSAQuery(box, assembly.getName(), detail);
      }
      else if(assembly instanceof TableVSAssembly) {
         return new TableVSAQuery(box, assembly.getName(), detail);
      }
      else if(assembly instanceof CrosstabVSAssembly) {
         return new CrosstabVSAQuery(box, assembly.getName(), detail);
      }
      else if(assembly instanceof CalcTableVSAssembly) {
         return new CalcTableVSAQuery(box, assembly.getName(), detail);
      }
      else if(assembly instanceof ChartVSAssembly && type == DataMap.PERIOD) {
         return new ChartPeriodVSAQuery(box, assembly.getName());
      }
      else if(assembly instanceof ChartVSAssembly) {
         ChartVSAQuery qry = new ChartVSAQuery(box, assembly.getName(), detail);
         qry.setBrush((type & DataMap.BRUSH) != 0);
         qry.setIgnoreRuntimeCondition(type == DataMap.NO_FILTER);
         qry.setBindingOnly(type == DataMap.BINDING);
         return qry;
      }
      else if(assembly instanceof SelectionListVSAssembly) {
         return new SelectionListVSAQuery(box, assembly.getName());
      }
      else if(assembly instanceof SelectionTreeVSAssembly) {
         return SelectionTreeVSAQuery.createVSAQuery(box, assembly.getName());
      }
      else if(assembly instanceof TimeSliderVSAssembly) {
         return new TimeSliderVSAQuery(box, assembly.getName());
      }
      else if(assembly instanceof CalendarVSAssembly) {
         return new CalendarVSAQuery(box, assembly.getName());
      }
      else if(assembly instanceof SelectionVSAssembly) {
         return new AbstractSelectionVSAQuery(box, assembly.getName());
      }
      else {
         throw new RuntimeException("Unsupported assembly found: " + assembly);
      }
   }

   /**
    * Normalize a table assembly created in a VSAQuery.
    * @param table the specified table assembly to normalize.
    */
   public static final void normalizeTable(TableAssembly table) {
      if(table == null) {
         return;
      }

      if(table instanceof ComposedTableAssembly) {
         ((ComposedTableAssembly) table).setHierarchical(false);
      }

      // the created table is always invisible
      table.setVisible(false);
   }

   /**
    * Fix condition list.
    * @param conds the specified condition list to be fixed.
    * @param cols the specified column selection of table assembly.
    */
   public static void fixConditionList(ConditionList conds, ColumnSelection cols) {
      fixConditionList(conds, cols, false);
   }

   private static void fixConditionList(ConditionList conds, ColumnSelection cols, boolean fuzzy) {
      if(conds == null) {
         return;
      }

      for(int i = 0; i < conds.getSize(); i += 2) {
         ConditionItem citem = conds.getConditionItem(i);

         if(citem.getAttribute() instanceof ColumnRef) {
            ColumnRef column = (ColumnRef) citem.getAttribute();
            ColumnRef ncolumn = fixConditionColumn(column, cols, fuzzy);

            // the condition is bound to a hidden date range column with a reserved name
            if(ncolumn != null) {
               citem.setAttribute(ncolumn);
            }
         }
      }
   }

   /**
    * Add the hidden date range column of a date range condition to the column selection.
    * @return the column the condition must be bound to when it is not the condition's own
    * column, i.e. a date range column renamed to a reserved name, otherwise null.
    */
   private static ColumnRef fixConditionColumn(ColumnRef column, ColumnSelection cols,
                                               boolean fuzzy)
   {
      if(column == null || cols == null || !(column.getDataRef() instanceof DateRangeRef)) {
         return null;
      }

      ColumnRef ncolumn = column.clone();
      DateRangeRef dref = (DateRangeRef) ncolumn.getDataRef();
      DataRef ref = dref.getDataRef();
      DataRef baseCol = ref == null ? null : cols.getAttribute(ref.getName(), true);

      if(baseCol == null) {
         baseCol = new ColumnRef((DataRef) ref.clone());
         cols.addAttribute(baseCol);
      }

      DataRef existing = cols.getAttribute(ncolumn.getName(), fuzzy);

      // a shared condition on a date range must not be taken as covered by a same-named
      // column that is not a date range, e.g. the pass-through of a date comparison runtime
      // calc field WeekOfYear(Date), which holds different values. Add the hidden date range
      // column for it instead (Bug #78446). fuzzy identifies the applySharedCondition path, its
      // only caller passing true; a new fuzzy caller gets this hidden column behavior too.
      if(existing != null && (!fuzzy || isDateRangeColumn(existing))) {
         return null;
      }

      // the hidden date range column must not share the name of the existing column: a date
      // comparison chart or crosstab groups on its runtime calc field by name, and a
      // same-named hidden column took over that group, so the brushed data lost the calc
      // column and its merged date part cells (Bug #78446). Use a reserved name for it and
      // bind the condition to it. A condition already bound to such a column (the second
      // call, for the other column selection) keeps its name.
      String attr = dref.getAttribute();
      boolean rename = existing != null && !isConditionColumnName(attr);

      if(rename) {
         attr = attr + CONDITION_COLUMN_SUFFIX;
      }

      String originalType = dref.getOriginalType();
      // DateRangeRef expects to point to the base ref (AttributeRef), not ColumnRef.
      // need to real base column (may be quanlified, e.g. Query2.orderdate), or the
      // group may be dropped in AggregateInfo.validate(). (60722)
      DataRef baseRef = baseCol instanceof ColumnRef ? ((ColumnRef) baseCol).getDataRef() : baseCol;
      dref = new DateRangeRef(attr, baseRef, dref.getDateOption());
      dref.setOriginalType(originalType);
      ncolumn.setDataRef(dref);

      if(rename) {
         // the name of the column is the date range's attribute, not an alias that a lookup
         // by attribute would still match
         ncolumn.setAlias(null);
      }

      ncolumn.setVisible(false);
      cols.addAttribute(ncolumn);
      return rename ? ncolumn : null;
   }

   /**
    * Check if the name is the reserved name of a hidden date range condition column.
    */
   private static boolean isConditionColumnName(String name) {
      return name != null && name.endsWith(CONDITION_COLUMN_SUFFIX);
   }

   /**
    * Create a viewsheet assembly query.
    * @param box the specified viewsheet sandbox.
    * @param vname the specified viewsheet assembly to be processed.
    */
   public VSAQuery(ViewsheetSandbox box, String vname) {
      super();

      this.box = box;
      this.vname = vname;
      this.createdTime = System.currentTimeMillis();
      locale = Catalog.getCatalog().getLocale();

      if(locale == null) {
         locale = Locale.getDefault();
      }
   }

   /**
    * Get table values and default cell formats.
    * @param table the specifield table.
    * @param index the binding data ref's index.
    * @param ingoreEmtpyString convert "" to null if true.
    * @return an array, index 0 is values which type is Object,
    *  index 1 is default format for the specified column.
    */
   public static Object[] getValueFormatPairs(XTable table, int index,
                                              boolean ingoreEmtpyString)
   {
      ArrayList vals = new ArrayList();
      // default cell format should same for all the value in one column
      Format dfmt = null;
      table.moreRows(Integer.MAX_VALUE);
      Object obj = null;

      for(int i = table.getHeaderRowCount(); i < table.getRowCount(); i++) {
         obj = table.getObject(i, index);

         if(ingoreEmtpyString && "".equals(obj)) {
            obj = null;
         }

         vals.add(obj);
         Format fmt = table instanceof TableLens ?
            ((TableLens) table).getDefaultFormat(i, index) : null;

         if(fmt != null) {
            dfmt = fmt;
         }
      }

      Object[] values = new Object[vals.size()];
      vals.toArray(values);
      return new Object[] {values, dfmt};
   }

   /**
    * Get the data.
    * @return the data of the query.
    */
   public abstract Object getData() throws Exception;

   /**
    * Check if this VSAQuery is for detail data.
    */
   public boolean isDetail() {
      return false;
   }

   protected TableAssembly mergePostCondition(TableAssembly table) {
      ConditionList pcond = createPostConds();

      if(pcond == null || pcond.isEmpty()) {
         return table;
      }

      List<ConditionListWrapper> conds = new ArrayList<>();
      AggregateInfo ainfo = table.getAggregateInfo();
      // capture before mirror creation — the mirror may have an empty AggregateInfo
      // even when the underlying table is aggregated, causing isAggregate() to return false
      boolean originalAggregated = ainfo != null && ainfo.isAggregated();

      if(ainfo != null && !ainfo.isEmpty()) {
         ColumnSelection columns = new ColumnSelection();

         for(int i = 0; i < ainfo.getAggregateCount(); i++) {
            AggregateRef ref = ainfo.getAggregate(i);
            columns.addAttribute(ref.getDataRef());
         }

         VSAssembly vassembly = getAssembly();

         if(vassembly instanceof ChartVSAssembly) {
            ChartVSAssembly chart = (ChartVSAssembly) vassembly;
            VSChartInfo cinfo = chart.getVSChartInfo();

            if(GraphTypes.isGeo(cinfo.getChartType())) {
               for(int i = 0; i < ainfo.getGroupCount(); i++) {
                  GroupRef ref = ainfo.getGroup(i);
                  columns.addAttribute(ref.getDataRef());
               }
            }
         }

         // replace with valid columns
         HierarchyListModel model = new HierarchyListModel(pcond);

         for(int i = model.getSize() - 1; i >= 0; i--) {
            if(model.isConditionItem(i)) {
               ConditionItem item = (ConditionItem) model.getElementAt(i);
               DataRef attr = item.getAttribute();
               attr = columns.getAttribute(attr.getName());

               if(attr != null) {
                  item.setAttribute(attr);
               }
            }
         }

         pcond.validate(columns);
      }

      conds.add(pcond);
      Worksheet ws = table.getWorksheet();

      if(ws != null) {
         // Register the configured table (which may have chart's AggregateInfo set by
         // createTableAssembly) so that MirrorTableAssembly.update() finds this version
         // rather than the original unmodified VS table from the WorksheetWrapper. (75263)
         ws.addAssembly(table);
         String mname = table.getName() + "_mirror";
         MirrorTableAssembly mirror = new MirrorTableAssembly(ws, mname, table);
         ws.addAssembly(mirror); // need to add to ws for MV transformation. (54096)

         if(ainfo != null && ainfo.getGroupCount() > 0) {
            boolean existDCMerge = Arrays.stream(ainfo.getGroups())
               .filter(group -> group.getDcMergeGroup() != null)
               .findAny().isPresent();

            if(existDCMerge) {
               mirror.setAggregateInfo(ainfo);
            }
         }

         table = mirror;
      }

      ainfo = table.getAggregateInfo();

      if(ainfo != null && ainfo.isAggregated()) {
         table.setAggregate(true);
      }

      boolean hasCubeMeasure = false;

      if(isCube() && conds != null) {
         ColumnSelection columnSelection = table.getColumnSelection(true);

         for(ConditionListWrapper cond : conds) {
            for(int i = 0; i < cond.getConditionSize(); i++) {
               ConditionItem conditionItem = cond.getConditionItem(i);

               if(conditionItem == null) {
                  continue;
               }

               DataRef attribute = conditionItem.getAttribute();

               if(attribute == null) {
                  continue;
               }

               DataRef col = columnSelection.getAttribute(attribute.getAttribute());

               if(col instanceof ColumnRef && VSEventUtil.isMeasure((ColumnRef) col)) {
                  hasCubeMeasure = true;
                  break;
               }
            }

            if(hasCubeMeasure) {
               break;
            }
         }
      }

      if(table.isAggregate() || originalAggregated || hasCubeMeasure) {
         ConditionListWrapper c = table.getPostRuntimeConditionList();

         if(c != null && !c.isEmpty()) {
            conds.add(c);
         }

         ConditionList list = ConditionUtil.mergeConditionList(conds, JunctionOperator.AND);
         table.setPostRuntimeConditionList(list);
         table.setProperty("Post_Condition_HasCubeMeasure", "" + hasCubeMeasure);
      }
      else {
         ConditionListWrapper c = table.getPreRuntimeConditionList();

         if(c != null && !c.isEmpty()) {
            conds.add(c);
         }

         ConditionList list = ConditionUtil.mergeConditionList(conds, JunctionOperator.AND);
         table.setPreRuntimeConditionList(list);
      }

      return table;
   }

   protected ConditionList createPostConds() {
      Viewsheet vs = getViewsheet();
      Assembly[] arr = vs.getAssemblies();
      List<ConditionListWrapper> conds = new ArrayList<>();

      for(Assembly assembly : arr) {
         if(assembly instanceof TimeSliderVSAssembly) {
            TimeSliderVSAssembly slider = (TimeSliderVSAssembly) assembly;

            if(slider.getSourceType() == XSourceInfo.VS_ASSEMBLY) {
               String source = slider.getTableName();

               if(getAssembly().getName().equals(source)) {
                  ConditionList cond = slider.getConditionList();

                  if(cond != null && !cond.isEmpty()) {
                     conds.add(cond);
                  }
               }
            }
         }
      }

      if(conds.size() <= 0) {
         return null;
      }

      return ConditionUtil.mergeConditionList(conds, JunctionOperator.AND);
   }

   /**
    * Check if is drill through operation.
    */
   private boolean isCube() {
      return getCubeType(getAssembly()) != null;
   }

   /**
    * Get the asset query sandbox.
    * @return the asset query sandbox.
    */
   protected AssetQuerySandbox getAssetQuerySandbox() {
      return box.getAssetQuerySandbox();
   }

   /**
    * Get the worksheet object in context.
    * @return the worksheet object in context.
    */
   protected Worksheet getWorksheet() {
      if(ws != null) {
         return ws;
      }

      // if contains condition list defined in viewsheet, wrap worksheet to
      // avoid it being polluted, for the table assembly in the worksheet will
      // be changed by merging condition lists
      if(VSUtil.createWsWrapper(getViewsheet(), getAssembly())) {
         return ws = new WorksheetWrapper(box.getWorksheet());
      }

      return ws = box.getWorksheet();
   }

   /**
    * Get the viewsheet assembly in context.
    * @return the viewsheet assembly in context.
    */
   protected VSAssembly getAssembly() {
      return getViewsheet().getAssembly(vname);
   }

   /**
    * Get the VSTableAssembly.
    */
   protected TableAssembly getVSTableAssembly(String name) {
      return getVSTableAssembly(name, false);
   }

   /**
    * Get the VSTableAssembly, do not filter the table columns if not analysis.
    */
   protected TableAssembly getVSTableAssembly(String name, boolean analysis) {
      return VSAQuery.getVSTableAssembly(name, shrink, getViewsheet(), getWorksheet());
   }

   /**
    * Get the VSTableAssembly, do not filter the table columns if not analysis.
    */
   public static TableAssembly getVSTableAssembly(String name, boolean shrink,
                                                  Viewsheet vs, Worksheet ws)
   {
      if(ws == null) {
         return null;
      }

      if(shrink) {
         VSUtil.shrinkTable(vs, ws);
      }

      // the base table and its viewsheet table are shared by the queries of all the requests
      // on the viewsheet, which fetch their data without the sandbox lock (74001). they are
      // changed in place here, so change them under the worksheet lock the copies of them
      // are taken with (77867)
      synchronized(ws) {
         TableAssembly base = (TableAssembly) ws.getAssembly(name);
         VSAQuery.appendCalcField(base, name, true, vs);

         TableAssembly table = ws.getVSTableAssembly(name);

         if(table instanceof MirrorTableAssembly) {
            ((MirrorTableAssembly) table).updateColumnSelection();
         }

         return table;
      }
   }

   /**
    * Get the TableAssembly.
    */
   protected TableAssembly getAssembly(String name) {
      Worksheet ws = getWorksheet();

      if(ws == null) {
         return null;
      }

      if(shrink) {
         VSUtil.shrinkTable(getViewsheet(), ws);
      }

      return (TableAssembly) ws.getAssembly(name);
   }

   /**
    * Get the viewsheet object in context.
    * @return the viewsheet object in context.
    */
   protected Viewsheet getViewsheet() {
      return box.getViewsheet();
   }

   /**
    * Get the viewsheet object in context.
    * @return the viewsheet object in context.
    */
   protected String getID() {
      return box.getID();
   }

   /**
    * Set the brush/zoom selection from chart to the specified table.
    * @param table the specified table.
    */
   protected void setSharedCondition(ChartVSAssembly chart, TableAssembly table) {
      setSharedCondition(chart, table, true);
   }

   /**
    * Set the brush/zoom/drill selection from chart to the specified table.
    * @param table the specified table.
    */
   protected void setSharedCondition(ChartVSAssembly chart, TableAssembly table, boolean brush) {
      if(table == null || getAssembly() == null) {
         return;
      }

      updateSharedChart(chart);
      applySharedCondition(chart, table, brush);
   }

   /**
    * Refresh the chart whose brush/zoom selection is shared, the step of
    * {@link #setSharedCondition(ChartVSAssembly, TableAssembly, boolean)} that executes
    * assemblies: updating the chart runs its dynamic values (scripts) and refreshes its
    * meta data, which can fetch the chart's source. A caller that applies the condition
    * while holding a monitor refreshes the chart first. (77030)
    */
   protected final void updateSharedChart(ChartVSAssembly chart) {
      if(chart != null) {
         try {
            box.updateAssembly(chart);
         }
         catch(LockRestoreException e) {
            // the sandbox lock was lost, not a chart error (runtime query path, 77153)
            throw e;
         }
         catch(Exception e) {
            LOG.warn("Failed to update chart assembly: " + chart.getAssemblyEntry(), e);
         }
      }
   }

   /**
    * Apply the brush/zoom/drill selection of a chart refreshed by
    * {@link #updateSharedChart(ChartVSAssembly)} to the specified table. It does not execute
    * any assembly.
    */
   protected final void applySharedCondition(ChartVSAssembly chart, TableAssembly table,
                                             boolean brush)
   {
      VSAssembly vsAssembly = getAssembly();

      if(table == null || vsAssembly == null) {
         return;
      }

      ColumnSelection cols = table.getColumnSelection();
      ConditionList conds = chart == null ? null
         : (brush ? chart.getBrushConditionList(cols, true) : null);

      if(conds != null && !conds.isEmpty()) {
         String tip = chart.getRuntimeTipView();

         if(vname.equals(tip)) {
            conds = null;
         }
      }

      ConditionListWrapper twrapper = vsAssembly.getTipConditionList();
      ConditionList tconds = twrapper == null ? null : twrapper.getConditionList();

      if(chart != null) {
         conds = VSAQuery.replaceGroupValues(conds, chart);
         tconds = VSAQuery.replaceGroupValues(tconds, chart);
      }

      // include tip condition
      if(tconds != null && !tconds.isEmpty()) {
         if(conds == null || conds.isEmpty()) {
            conds = tconds;
         }
         else {
            List<ConditionList> list = new ArrayList<>();
            list.add(conds);
            list.add(tconds);
            conds = ConditionUtil.mergeConditionList(list, JunctionOperator.AND);
         }
      }

      // process shared drillFilter.
      ConditionList drillFilterConds;

      if(DateComparisonUtil.appliedDateComparison(vsAssembly.getVSAssemblyInfo())) {
         drillFilterConds = null;
      }
      else {
         drillFilterConds = ConditionUtil.getMergedDrillFilterCondition(getViewsheet(),
                                                                                                    ConditionUtil.getAssemblySource(vsAssembly));
      }

      // execute will change field name of condition list, so need clone
      drillFilterConds = ConditionUtil.isEmpty(drillFilterConds) ? null : drillFilterConds.clone();

      if(ConditionUtil.isEmpty(conds)) {
         conds = drillFilterConds;
      }
      else if(!ConditionUtil.isEmpty(drillFilterConds)) {
         List<ConditionList> list = new ArrayList<>();
         list.add(conds.getConditionList());
         list.add(drillFilterConds);
         conds = ConditionUtil.mergeConditionList(list, JunctionOperator.AND);
      }

      if(ConditionUtil.isEmpty(conds)) {
         return;
      }

      // fixConditionList may bind condition items to other columns. conds can hold the
      // assembly's own tip condition items (replaceGroupValues keeps the items), so copy the
      // items too (Bug #78446)
      conds = conds.clone();
      // keep the pre conditions of the bound table (the assembly's own and its date comparison)
      ConditionListWrapper existing = table.getPreRuntimeConditionList();

      if(existing != null && !existing.isEmpty()) {
         List<ConditionList> merged = new ArrayList<>();
         merged.add(existing.getConditionList());
         merged.add(conds);
         conds = ConditionUtil.mergeConditionList(merged, JunctionOperator.AND);
      }

      table.setPreRuntimeConditionList(conds);
      // add date range ref to column selection
      fixConditionList(conds, cols, true);
      fixConditionList(conds, table.getColumnSelection(true), true);
   }

   /**
    * Get cube type of source info.
    */
   public static String getCubeType(VSAssembly assembly) {
      SourceInfo sinfo = VSUtil.getCubeSource(assembly);
      return sinfo == null ? null : VSUtil.getCubeType(sinfo.getPrefix(), sinfo.getSource());
   }

   /**
    * Replace the condition against group name with group values.
    */
   public static ConditionList replaceGroupValues(ConditionList conds,
                                                  ChartVSAssembly chart) {
      return replaceGroupValues(conds, chart, false);
   }

   /**
    * Replace the condition against group name with group values.
    */
   public static ConditionList replaceGroupValues(ConditionList conds,
      ChartVSAssembly chart, boolean detail)
   {
      VSChartInfo cinfo = chart.getVSChartInfo();
      DataRef[] arr = cinfo.getRTFields();

      return replaceGroupValues(conds, chart, detail, arr);
   }

   /**
    * Replace the condition against group name with group values.
    */
   public static ConditionList replaceGroupValues(ConditionList conds,
      CrosstabVSAssembly crosstab, boolean detail)
   {
      VSCrosstabInfo cinfo = crosstab.getVSCrosstabInfo();
      DataRef[] cols = cinfo == null ? null : cinfo.getRuntimeColHeaders();
      cols = cols == null ? new DataRef[0] : cols;
      DataRef[] rows = cinfo == null ? null : cinfo.getRuntimeRowHeaders();
      rows = rows == null ? new DataRef[0] : rows;
      DataRef[] groups = new DataRef[cols.length + rows.length];
      System.arraycopy(cols, 0, groups, 0, cols.length);
      System.arraycopy(rows, 0, groups, cols.length, rows.length);

      return replaceGroupValues(conds, crosstab, detail, groups);
   }

   /**
    * Replace the condition against group name with group values.
    */
   private static ConditionList replaceGroupValues(ConditionList conds,
      DataVSAssembly assembly, boolean detail, DataRef[] arr)
   {
      String ctype = getCubeType(assembly);
      boolean drillThrough = detail && (XCube.SQLSERVER.equals(ctype) ||
                                        XCube.MONDRIAN.equals(ctype));
      ConditionList nconds = new ConditionList();
      Map<Integer, List<ConditionItem>> map = new HashMap<>();

      for(int i = 0; conds != null && i < conds.getSize(); i++) {
         HierarchyItem item = conds.getItem(i);

         if(!(item instanceof ConditionItem)) {
            nconds.append(item);
            continue;
         }

         ConditionItem citem = (ConditionItem) item;
         Condition cexpr = citem.getCondition();

         if(cexpr.getValueCount() > 1 && cexpr.getOperation() != XCondition.ONE_OF) {
            nconds.append(item);
            continue;
         }

         ConditionList gconds = null;
         boolean grouped = false;
         VSDimensionRef dim = null;
         XNamedGroupInfo groups = null;

         for(DataRef ref : arr) {
            if(!(ref instanceof VSDimensionRef)) {
               continue;
            }

            dim = (VSDimensionRef) ref;
            String fullname = dim.getFullName();
            String name = citem.getAttribute().getName();

            if(!(name.equals(fullname) || ("DataGroup(" + name + ")").equals(fullname))) {
               continue;
            }

            if(dim.isNameGroup()) {
               grouped = true;
               groups = dim.getNamedGroupInfo();
               break;
            }
         }

         ColumnRef cref = null;

         if(grouped) {
            ColumnRef acref = (ColumnRef) dim.getDataRef();
            DataRef ref2 = new AttributeRef(null, acref.getAttribute());
            cref = new ColumnRef(ref2);
         }

         boolean isNull = (cexpr.getOperation() == Condition.NULL);
         boolean negated = cexpr.isNegated();

         if(grouped && cexpr.getOperation() == XCondition.ONE_OF) {
            // insertion order, so the emitted list is deterministic
            Set<Object> values = new LinkedHashSet<>();
            // dim.getDataRef() is the actual column being grouped, already in scope from the
            // loop above -- the more correct source for this dtype regardless of groups' own
            // concrete type (groups' own embedded DataRef, where it exists at all, is a
            // separate, occasionally-stale copy of the same information).
            String dtype = dim.getDataRef().getDataType();
            boolean stringType = XSchema.STRING.equals(dtype);
            boolean hasNull = false;
            boolean hasBlank = false;

            for(int j = 0; j < cexpr.getValueCount(); j++) {
               Object val = cexpr.getValue(j);
               String nval = getGroupName(val);
               ConditionList agconds = groups.getGroupCondition(nval);
               List<Object> members = new ArrayList<>();

               if(agconds != null && agconds.getSize() != 0) {
                  if(NamedGroupConditionUtil.needsColumnResolution(groups)) {
                     agconds = (ConditionList) agconds.clone();
                     NamedGroupConditionUtil.resolveConditionColumn(
                        agconds, dim.getDataRef().getAttribute());
                  }

                  for(int k = 0; k < agconds.getSize(); k++) {
                     HierarchyItem gitem = agconds.getItem(k);

                     if(gitem instanceof ConditionItem) {
                        ConditionItem gcond = (ConditionItem) gitem;
                        members.add(gcond.getCondition().getValue(0));
                     }
                  }
               }
               else {
                  if(val instanceof String && !stringType) {
                     val = Tool.getData(dtype, val);
                  }

                  members.add(val);
               }

               // keep null and the blank string out of the IN list. null becomes an
               // IS NULL item, and '' its own = '' item right after it, so the pair stays
               // visible to ConditionListHandler's Oracle blank-pair rewrite (#83180)
               for(Object member : members) {
                  if(member == null) {
                     hasNull = true;
                  }
                  else if(stringType && "".equals(member)) {
                     hasBlank = true;
                  }
                  else {
                     values.add(member);
                  }
               }
            }

            int parts = (values.isEmpty() ? 0 : 1) + (hasNull ? 1 : 0) + (hasBlank ? 1 : 0);

            if(parts == 0) {
               citem.setAttribute(cref);
               nconds.append(item);
               continue;
            }

            // a group value matches any of its members (OR), an excluded one none of
            // them (AND). Nest the block one level down when it has several parts, as
            // the single-value branch does, so it does not merge with the next item
            int lvl = parts > 1 ? citem.getLevel() + 1 : citem.getLevel();
            int junc = negated ? JunctionOperator.AND : JunctionOperator.OR;
            boolean first = true;

            if(!values.isEmpty()) {
               cexpr.removeAllValues();

               for(Object val : values) {
                  cexpr.addValue(val);
               }

               citem.setAttribute(cref);
               citem.setLevel(lvl);
               nconds.append(citem);
               first = false;
            }

            if(hasNull) {
               if(!first) {
                  nconds.append(new JunctionOperator(junc, lvl));
               }

               Condition ncond = new Condition(dtype);
               ncond.setOperation(XCondition.NULL);
               ncond.setNegated(negated);
               nconds.append(new ConditionItem(cref, ncond, lvl));
               first = false;
            }

            if(hasBlank) {
               if(!first) {
                  nconds.append(new JunctionOperator(junc, lvl));
               }

               // must be typed STRING, the Oracle blank-pair rule only matches string items
               Condition bcond = new Condition(XSchema.STRING);
               bcond.setOperation(XCondition.EQUAL_TO);
               bcond.addValue("");
               bcond.setNegated(negated);
               nconds.append(new ConditionItem(cref, bcond, lvl));
            }

            continue;
         }

         String nval = getGroupName(cexpr.getValue(0));
         gconds = grouped && !isNull ? groups.getGroupCondition(nval) : null;

         if(gconds != null && !gconds.isEmpty() && NamedGroupConditionUtil.needsColumnResolution(groups)) {
            gconds = (ConditionList) gconds.clone();
            NamedGroupConditionUtil.resolveConditionColumn(gconds, dim.getDataRef().getAttribute());
         }

         if(gconds != null && !gconds.isEmpty() && negated) {
            gconds = (ConditionList) gconds.clone();
            gconds.negate();
         }

         if(gconds == null || gconds.getSize() == 0) {
            if(grouped) {
               citem.setAttribute(cref);

               if(!isNull) {
                  // dim.getDataRef() is the actual column being grouped -- see the ONE_OF
                  // branch's identical note above.
                  String dtype = dim.getDataRef().getDataType();

                  if(!XSchema.STRING.equals(dtype)) {
                     cexpr.setType(dtype);
                     HashSet values = new HashSet<>();

                     for(int j = 0; j < cexpr.getValueCount(); j++) {
                        Object val = cexpr.getValue(j);

                        if(val instanceof String) {
                           values.add(Tool.getData(dtype, val));
                        }
                        else {
                           values.add(val);
                        }
                     }

                     cexpr.removeAllValues();

                     for(Object val : values) {
                        cexpr.addValue(val);
                     }
                  }
               }
            }

            nconds.append(item);
            continue;
         }

         // replace condition with new items
         if(drillThrough) {
            nconds.append(item);

            for(int k = 0; k < gconds.getSize(); k++) {
               HierarchyItem gitem = gconds.getItem(k);

               if(gitem instanceof ConditionItem) {
                  ConditionItem gcond = (ConditionItem) gitem;

                  // Only SNamedGroupInfo's own per-group conditions are single-value, always
                  // against the grouped column itself -- forcing every item onto cref is safe
                  // for it. An Expert group's conditions may genuinely reference other columns
                  // (e.g. group by revenue tier using a different column's value), already
                  // correctly attributed by the time they get here -- forcing them onto cref
                  // would corrupt a compound, multi-column condition.
                  if(groups instanceof SNamedGroupInfo) {
                     gcond.setAttribute(cref);
                  }

                  gcond.setLevel(item.getLevel());

                  ConditionItem gcond0 = (ConditionItem) gcond.clone();
                  List<ConditionItem> list = map.get(Integer.valueOf(i));

                  if(list == null) {
                     list = new ArrayList();
                  }

                  map.put(Integer.valueOf(nconds.getSize() - 1), list);
                  list.add(gcond0);
               }
            }
         }
         else {
            for(int k = 0; k < gconds.getSize(); k++) {
               HierarchyItem gitem = gconds.getItem(k);

               if(gitem instanceof ConditionItem) {
                  ConditionItem gcond = (ConditionItem) gitem;

                  // See the drillThrough branch's identical note above.
                  if(groups instanceof SNamedGroupInfo) {
                     gcond.setAttribute(cref);
                  }
               }

               gitem.setLevel(gitem.getLevel() + citem.getLevel() + 1);
               nconds.append(gitem);
            }
         }
      }

      if(drillThrough) {
         List<ConditionList> nlist = new ArrayList();
         List<ConditionList> list =
            ConditionUtil.separateConditionList(nconds, JunctionOperator.OR, true);

         for(int i = 0, colIdx = 0; i < list.size(); i++) {
            ConditionList clist0 = list.get(i);
            nlist.addAll(getGroupConditions(clist0, colIdx, map, 0));
            colIdx += clist0.getSize() + 1;
         }

         if(nlist.size() > 0) {
            nconds = ConditionUtil.mergeConditionList(nlist, JunctionOperator.OR);
         }
      }

      nconds.validate(false);
      return nconds;
   }

   private static String getGroupName(Object value) {
      String groupName = (value + "").trim();
      int idx1 = groupName.lastIndexOf("[");
      int idx2 = groupName.lastIndexOf("]");

      return idx1 >= 0 && idx2 >= 0 ?
         groupName.substring(idx1 + 1, idx2) : groupName;
   }

   private static List<ConditionList> getGroupConditions(ConditionList clist,
      int startIndex, Map<Integer, List<ConditionItem>> map, int current)
   {
      List<ConditionList> list = new ArrayList();

      for(int i = current; i < clist.getSize(); i++) {
         List<ConditionItem> citems = map.get(Integer.valueOf(startIndex + i));

         if(citems == null) {
            continue;
         }

         for(int j = 0; j < citems.size(); j++) {
            ConditionList clist0 = (ConditionList) clist.clone();
            ConditionItem citem = citems.get(j);
            citem.setLevel(clist0.getItem(i).getLevel());
            clist0.setItem(i, citem);
            list.addAll(getGroupConditions(clist0, startIndex, map, i + 1));
         }

         break;
      }

      if(list.size() == 0) {
         list.add(clist);
      }

      return list;
   }

   /**
    * Execute a table assembly and return a table lens.
    * @param table the specified table assembly.
    * @return the table lens as the result.
    */
   protected TableLens getTableLens(TableAssembly table) throws Exception {
      AssetQuerySandbox wbox = box.getAssetQuerySandbox();

      if(wbox == null) {
         return null;
      }

      removeUnusedCalcFields(table);
      replaceConditionRef(table);

      // analyze mode should limit rows so it doesn't take a long time
      int mode;
      TableAssembly table2 = null;
      boolean cruntime = AssetUtil.containsRuntimeCondition(table, true);
      boolean limited = box.isTimeLimited(vname);
      boolean vsMeta = false;

      if(isDetail()) {
         table.setProperty("isDetail", "true");
      }

      if(isMetadata()) {
         VSAssembly vsobj = getAssembly();
         boolean vsSrc = false;

         if(vsobj instanceof DataVSAssembly) {
            SourceInfo sourceInfo = ((DataVSAssembly) vsobj).getSourceInfo();
            vsSrc = sourceInfo != null && sourceInfo.getType() == SourceInfo.VS_ASSEMBLY;
         }

         // if bound to vs-assembly, need to use live data for meta
         if(vsSrc) {
            mode = AssetQuerySandbox.LIVE_MODE;
            vsMeta = true;
         }
         else {
            mode = AssetQuerySandbox.DESIGN_MODE;
         }

         if(getViewsheet().getViewsheetInfo().isMetadata()) {
            table.setProperty("metadata", "true");
         }
      }
      else if(box.getMode() == AbstractSheet.SHEET_RUNTIME_MODE) {
         mode = AssetQuerySandbox.RUNTIME_MODE;
      }
      else if(getViewsheet().getViewsheetInfo().isMetadata()) {
         mode = AssetQuerySandbox.DESIGN_MODE;
         table.setProperty("metadata", "true");
      }
      else {
         mode = AssetQuerySandbox.LIVE_MODE;
      }

      if(!wbox.isIgnoreFiltering() && !cruntime && mode == AssetQuerySandbox.LIVE_MODE) {
         table2 = (TableAssembly) table.clone();
      }

      // @by billh, since v10.3, this function is removed per suggestion
      // from US team, for metadata mode is available for a given viewshseet
      boolean tryIgnoring = false;
         // "true".equals(SreeEnv.getProperty("asset.ignore.filtering"));
      // cancel the pending query if any
      QueryManager qmgr = getQueryManager();

      if(Q_CANCEL.get() != Boolean.FALSE) {
         qmgr.cancelForQuery();
      }

      // another cancel from here on may stop the fetch, or the reading of the table it
      // returns, early (#78033)
      synchronized(qmgr) {
         fetchQueryManager = qmgr;
         fetchCancelCount = qmgr.getCancelCount();
         fetchQueryCancelCount = qmgr.getQueryCancelCount();
      }

      wbox.setQueryManager(qmgr); // was box.getQueryManager()
      wbox.setTimeLimited(table.getName(), limited);

      table.setProperty("assetName", box.getSheetName());

      // execute script here instead of waiting for MVQueryBuilder. Otherwise
      // the VS objects are not accessible in the script.
      executeExpressions(table, box, mode);
      Set ignored = markVariables(table, wbox, mode, limited,
                                  box.getTouchTimestamp(), qmgr);

      XUtil.VS_ASSEMBLY.set(getAssembly().getName());
      String vassembly = getAssembly().getAbsoluteName();
      Matcher matcher = TEMP_CALC_CROSSTAB_PATTERN.matcher(vassembly);

      if(matcher.matches() && matcher.groupCount() == 1) {
         vassembly = matcher.group(1);
      }

      try {
         TableLens lens = getDataWithoutSandboxLock(table, wbox, ignored, mode, limited, qmgr);

         List<Exception> exs = WorksheetService.ASSET_EXCEPTIONS.get();

         if(table2 != null && lens != null && lens.moreRows(0) && !lens.moreRows(1) &&
            tryIgnoring)
         {
            wbox.setIgnoreFiltering(true);
            lens = getDataWithoutSandboxLock(table, wbox, null, mode, true, qmgr);
            exs = WorksheetService.ASSET_EXCEPTIONS.get();

            if(exs != null) {
               String msg = Catalog.getCatalog().
                  getString("common.ignore.filtering");
               exs.add(new MessageException(msg, LogLevel.INFO, true, ConfirmException.INFO));
            }
         }
         else if(mode == AssetQuerySandbox.LIVE_MODE &&
                 exs != null && !exs.isEmpty() && lens instanceof TableFilter2 &&
                 ((TableFilter2) lens).getTable() instanceof XNodeMetaTable)
         {
            String msg = Catalog.getCatalog().
               getString("common.viewsheet.failoverMetadata");
            exs.add(new MessageException(msg));
            setMetadata(true);
            getViewsheet().getViewsheetInfo().setMetadata(true);
         }

         // using live data as meta data for vs-assembly as source
         // it's used during crosstab conversion to calc
         if(vsMeta) {
            lens = new MaxRowsTableLens(lens, 1);
         }

         return lens;
      }
      finally {
         XUtil.VS_ASSEMBLY.set(null);
      }
   }

   /**
    * Get the manager that tracks and cancels the queries of this object.
    */
   protected QueryManager getQueryManager() {
      return box.getQueryManager(vname);
   }

   /**
    * Fetch data from the asset data cache without holding a sandbox lock.
    *
    * <p>AssetDataCache.getData() blocks until the query has fully executed (it joins the
    * processor thread) and, while computing the cache key, may fault swapped-out data back
    * into memory by way of XSwapper.waitForMemory(), which can wait for as long as the
    * memory state stays critical. Holding a sandbox read lock across that blocks every
    * thread waiting for the write lock and -- because the sandbox lock is non-fair -- every
    * reader queued behind those writers, which wedges the entire viewsheet and leaves the
    * chart loading forever.
    *
    * <p>ViewsheetSandbox.doExecuteData() already releases all locks before calling
    * query.getData() for exactly this reason (74001), but the VSAQuery subclasses re-acquire
    * a read lock inside the fetch (ChartVSAQuery/TableVSAQuery/CrosstabVSAQuery
    * getTableLens()), which defeats it. Releasing here restores that invariant regardless of
    * which path reached the cache. The assembly mutations happen before this call and the
    * fetch itself does not mutate assembly state, so it is safe to release.
    *
    * <p><b>Callers must not hold any object monitor that a sandbox-lock holder can need.</b>
    * restoreLocks() blocks re-acquiring the sandbox lock, so holding such a monitor across
    * this call inverts the lock order every write path uses -- the write path takes the
    * sandbox lock first and the assembly info monitor second -- and deadlocks the whole
    * viewsheet. That is what AbstractCrosstabVSAQuery.getTableLens0() did with the
    * VSCrosstabInfo monitor until 76549. The same caution applies to any nested fetch that
    * reaches ViewsheetSandbox.doExecuteData(), which releases the locks the same way.
    */
   private TableLens getDataWithoutSandboxLock(TableAssembly table, AssetQuerySandbox wbox,
                                               Set ignored, int mode, boolean limited,
                                               QueryManager qmgr)
      throws Exception
   {
      box.unlockAll();

      try {
         return AssetDataCache.getCache().getData(
            box.getID(), table, wbox, ignored, mode, limited, box.getTouchTimestamp(), qmgr);
      }
      finally {
         box.restoreLocks();
      }
   }

   /**
    * Mark a variable is not used for this table execution,
    * if a variable is not in use, then it will not add to cache key.
    * @return the set of ignored variables
    */
   private Set markVariables(
      TableAssembly table, AssetQuerySandbox wbox, int mode,
      boolean limited, long ts, QueryManager qmgr)
   {
      VariableTable vars = wbox.getVariableTable();
      Set<String> notTouched = new HashSet<>();

      if(vars == null) {
         return notTouched;
      }

      try {
         table = (TableAssembly) table.clone();

         AssetQuery query = AssetQuery.createAssetQuery(table, mode, wbox,
                                                        false, ts, true, false);
         query.setTimeLimited(limited);
         query.setQueryManager(qmgr);
         StringBuilder buf = new StringBuilder();
         query.getQueryPlan().writeContent(buf);
         Set<String> vpmUsedParameters = query.getVPMUsedParameters();
         VSAssembly vsobj = getAssembly();

         // for MV query, the query plan doesn't include detailed
         // information so parameters defined in VS will be missing
         if(vsobj instanceof DynamicBindableVSAssembly) {
            buf.append(((DynamicBindableVSAssembly) vsobj).getPreConditionList());
         }

         Set<String> cvars = new HashSet<>();
         // composed table? recursive has been maintained
         UserVariable[] uvars = table.getAllVariables();

         for(UserVariable uvar : uvars) {
            cvars.add(uvar.getName());
         }

         Enumeration<String> keys = vars.keys();

         while(keys.hasMoreElements()) {
            String key = keys.nextElement();

            if(VariableTable.isBuiltinVariable(key) ||
               VariableTable.isContextVariable(key) ||
               vars.isInternalParameter(key) || cvars.contains(key) ||
               vpmUsedParameters.contains(key))
            {
               continue;
            }

            // a very simple mechanism, can be enhanced
            if(buf.indexOf(key) >= 0) {
               continue;
            }

            notTouched.add(key);
         }

         String filters = SreeEnv.getProperty("jdbc.query.filter");

         if(filters != null && !filters.trim().isEmpty()) {
            for(String filterClass : filters.trim().split(",")) {
               try {
                  JDBCQueryFilter filter = (JDBCQueryFilter)
                     Class.forName(
                        Tool.convertUserClassName(filterClass)).newInstance();
                  notTouched.removeAll(filter.getIncludedParameters(vars));
               }
               catch(Exception exc) {
                  LOG.warn("Failed to instantiate query filter class: " + filterClass,
                     exc);
               }
            }
         }
      }
      catch(Throwable e) {
         LOG.warn("Failed to search variables: " + table.getName(), e);
      }

      // add calculate field parameter
      while(table != null) {
         ColumnSelection sel = table.getColumnSelection(true);

         for(int i = 0; i < sel.getAttributeCount(); i++) {
            DataRef ref = sel.getAttribute(i);
            checkVariable(ref, notTouched);
         }

         AggregateInfo ainfo = table.getAggregateInfo();

         if(ainfo != null) {
            for(int i = 0; i < ainfo.getGroupCount(); i++) {
               checkVariable(ainfo.getGroup(i), notTouched);
            }

            for(int i = 0; i < ainfo.getAggregateCount(); i++) {
               checkVariable(ainfo.getAggregate(i), notTouched);
            }
         }

         if(table instanceof MirrorTableAssembly) {
            table = ((MirrorTableAssembly) table).getTableAssembly();
         }
         else {
            break;
         }
      }

      return notTouched;
   }

   private static void checkVariable(DataRef ref, Set<String> notTouched) {
      ExpressionRef eref = null;

      while(ref != null) {
         if(ref instanceof ExpressionRef && !(ref instanceof AliasDataRef)) {
            eref = (ExpressionRef) ref;
            break;
         }

         if(ref instanceof DataRefWrapper) {
            ref = ((DataRefWrapper) ref).getDataRef();
         }
         else {
            break;
         }
      }

      if(eref != null) {
         String exp = eref.getExpression();

         if(exp != null) {
            Iterator<String> it = notTouched.iterator();

            while(it.hasNext()) {
               String notKey = it.next();

               if(exp.contains(notKey)) {
                  it.remove();
               }
            }
         }
      }
   }

   /**
    * Execute the condition expressions and replace with value.
    */
   private static void executeExpressions(TableAssembly table,
                                          ViewsheetSandbox box, int mode)
   {
      executeExpressions(table.getPreRuntimeConditionList(), box, mode);

      if(table instanceof ComposedTableAssembly) {
         TableAssembly[] tbls =
            ((ComposedTableAssembly) table).getTableAssemblies(false);

         if(tbls != null) {
            for(TableAssembly tbl : tbls) {
               executeExpressions(tbl, box, mode);
            }
         }
      }
   }

   /**
    * Execute the condition expressions and replace with value.
    */
   private static void executeExpressions(ConditionListWrapper wrapper,
                                          ViewsheetSandbox box, int mode)
   {
      if(wrapper == null || box == null) {
         return;
      }

      ConditionList condlist = wrapper.getConditionList();

      for(int i = 0; i < condlist.getSize(); i++) {
         XCondition xcond = condlist.getXCondition(i);

         if(xcond != null && xcond instanceof Condition) {
            Condition cond = (Condition) xcond;

            for(int k = 0; k < cond.getValueCount(); k++) {
               Object val = cond.getValue(k);

               if(val instanceof ExpressionValue) {
                  String type = ((ExpressionValue) val).getType();

                  try {
                     val = executeScript(cond, (ExpressionValue) val, box, mode);
                     cond.setValue(k, val);
                  }
                  catch(Exception e) {
                     if(ExpressionValue.JAVASCRIPT.equals(type)) {
                        throw e;
                     }
                     else {
                        throw new RuntimeException(
                           "SQL Expressions are not currently supported on viewsheet assemblies");
                     }
                  }
               }
            }
         }
      }
   }

   /**
    * Execute the mv condition.
    * @param mode the mode of the worksheet query the condition belongs to.
    */
   private static Object executeScript(Condition cond, ExpressionValue eval,
                                       ViewsheetSandbox vbox, int mode)
   {
      Object val = null;
      String exp = eval.getExpression();
      AssetQuerySandbox box = vbox.getAssetQuerySandbox();
      Viewsheet vs = vbox == null ? null : vbox.getViewsheet();
      ScriptEnv senv = box.getScriptEnv();
      ScriptScope scope = null;
      // a condition expression is written by end users, run it restricted (bug #77396)
      boolean restricted = FormulaContext.isRestricted();

      try {
         FormulaContext.setRestricted(true);
         // in pool mode the shared scope is never given a query's mode (bug #76960), so
         // the script gets a view with this query's own mode (bug #77123)
         scope = box.isScriptPoolMode() ?
            box.getScope().queryView(box.getVariableTable(), mode) : box.getScope();
         val = senv.exec(ScriptStateLint.checkCondition(senv.compile(exp), exp, scope, "viewsheet condition"),
                         scope, null, vs);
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

      return PreAssetQuery.getScriptValue(val, cond);
   }

   /**
    * Check a viewsheet condition expression before it is committed (bug #78260). A script that
    * fails during the real refresh is swallowed by the viewsheet sandbox, leaving the table with
    * no data and the write reported as a success, so the only chance to tell the caller is here.
    *
    * @return {@code null} when the expression evaluates, otherwise the script's error message
    *         (a runtime failure that may be transient, e.g. a selection that has no value yet).
    * @throws ScriptException if the expression has a syntax error, which is never transient.
    */
   public static String checkConditionExpression(String exp, ViewsheetSandbox vbox)
      throws ScriptException
   {
      return evaluateConditionExpression(exp, vbox).error();
   }

   /**
    * The outcome of evaluating a condition or highlight expression at set time: the script error
    * (null when it evaluated) and the value it evaluated to, as {@code ConditionGroup} sees it.
    */
   public record ExpressionResult(String error, Object value) {
   }

   /**
    * {@link #checkConditionExpression}, but also returns the evaluated value so the caller can
    * tell whether it is a list, which a single-valued operator would silently cut to its first
    * element.
    */
   public static ExpressionResult evaluateConditionExpression(String exp, ViewsheetSandbox vbox)
      throws ScriptException
   {
      AssetQuerySandbox box = vbox.getAssetQuerySandbox();
      ScriptEnv senv = box.getScriptEnv();
      checkSyntax(senv, exp);
      Object compiled;

      try {
         compiled = senv.compile(exp);
      }
      catch(Exception ex) {
         throw new ScriptException("Script error: " + ex.getMessage());
      }

      try {
         ScriptScope scope = box.isScriptPoolMode() ?
            box.getScope().queryView(box.getVariableTable(), 0) : box.getScope();
         return new ExpressionResult(null, senv.exec(compiled, scope, null, vbox.getViewsheet()));
      }
      catch(Exception ex) {
         return new ExpressionResult(ex.getMessage() == null ? ex.toString() : ex.getMessage(),
                                     null);
      }
   }

   /**
    * Check a highlight condition expression before it is committed (bug #78567). Highlights are
    * evaluated by {@code ConditionGroup.getExpressionVal}, which swallows a script failure and
    * leaves the rule unresolved, so the highlight silently never applies. This evaluates the
    * expression in that same context -- the condition sandbox, a fresh asset-query scope, restricted
    * mode, and the sql {@code $(var)} to {@code parameter.var} rewrite -- not the one
    * {@link #checkConditionExpression} uses.
    *
    * @return {@code null} when the expression evaluates (or, like the renderer, is skipped
    *         because the variable it reads has no value), otherwise the script's error message.
    * @throws ScriptException if the expression has a syntax error, which is never transient.
    */
   public static String checkHighlightExpression(String exp, boolean sql, ViewsheetSandbox vbox)
      throws ScriptException
   {
      return evaluateHighlightExpression(exp, sql, vbox).error();
   }

   /** {@link #checkHighlightExpression}, but also returns the evaluated value. */
   public static ExpressionResult evaluateHighlightExpression(String exp, boolean sql,
                                                              ViewsheetSandbox vbox)
      throws ScriptException
   {
      AssetQuerySandbox box = vbox.getConditionAssetQuerySandbox(vbox.getViewsheet());
      ScriptEnv senv = box.getScriptEnv();
      String varName = null;

      if(sql) {
         int idx1 = exp.indexOf("$(");
         int idx2 = exp.indexOf(")");

         if(idx1 >= 0 && idx2 > idx1 + 2) {
            varName = exp.substring(idx1 + 2, idx2);
            exp = exp.substring(0, idx1) + "parameter." + varName + exp.substring(idx2 + 1);
         }
      }
      else {
         int idx1 = exp.indexOf("parameter.");

         if(idx1 >= 0) {
            String rest = exp.substring(idx1 + 10);
            int j = 0;

            while(j < rest.length() &&
               (Character.isLetterOrDigit(rest.charAt(j)) || rest.charAt(j) == '_'))
            {
               j++;
            }

            varName = rest.substring(0, j);
         }
      }

      checkSyntax(senv, exp);
      Object compiled;

      try {
         compiled = senv.compile(exp);
      }
      catch(Exception ex) {
         throw new ScriptException("Script error: " + ex.getMessage());
      }

      Object vval;

      try {
         vval = box.getVariableTable().get(varName);
      }
      catch(Exception ex) {
         vval = null;
      }

      if(varName != null && vval == null) {
         // the renderer does not run the script until the variable has a value
         return new ExpressionResult(null, null);
      }

      boolean restricted = FormulaContext.isRestricted();

      try {
         FormulaContext.setRestricted(true);
         return new ExpressionResult(
            null, senv.exec(compiled, box.createAssetQueryScope(), null, vbox.getViewsheet()));
      }
      catch(Exception ex) {
         return new ExpressionResult(ex.getMessage() == null ? ex.toString() : ex.getMessage(),
                                     null);
      }
      finally {
         FormulaContext.setRestricted(restricted);
      }
   }

   /**
    * Parse the script without running it. Compilation is lazy, so a syntax error otherwise only
    * shows when the script runs, where it cannot be told from a runtime error that merely
    * happens to be a SyntaxError (JSON.parse of a not-yet-set parameter, a bad RegExp).
    */
   private static void checkSyntax(ScriptEnv senv, String exp) throws ScriptException {
      try {
         senv.checkFunction("viewsheet condition", exp);
         return;
      }
      catch(IllegalStateException ex) {
         return; // engine not initialized: nothing to parse with, leave it to the run
      }
      catch(Exception ex) {
         throw new ScriptException("Script error: " + ex.getMessage());
      }
   }

   /**
    * Append detail calc field to table assembly.
    */
   protected void appendDetailCalcField(TableAssembly table, String tname) {
      appendCalcField(table, tname, true, getViewsheet());
   }

   /**
    * Append detail calc field to table assembly.
    */
   protected void appendAggCalcField(TableAssembly table, String tname) {
      appendCalcField(table, tname, false, getViewsheet());
   }

   /**
    * Append calc field to table assembly.
    */
   public static void appendCalcField(TableAssembly table, String tname,
                                      boolean detail, Viewsheet vs)
   {
      appendCalcFieldWithType(table, tname, detail, false, vs);
   }

   protected static void appendCalcFieldWithType(TableAssembly table, String tname,
                                                 boolean detail, boolean rangeOnly, Viewsheet vs)
   {
      if(table == null) {
         return;
      }

      CalculateRef[] calcs = vs.getCalcFields(tname);

      if(calcs == null) {
         return;
      }

      Worksheet ws = table.getWorksheet();

      // the table is shared by concurrent queries, see getVSTableAssembly (77867)
      if(ws != null) {
         synchronized(ws) {
            appendCalcFields(table, calcs, detail, rangeOnly);
         }
      }
      else {
         appendCalcFields(table, calcs, detail, rangeOnly);
      }
   }

   private static void appendCalcFields(TableAssembly table, CalculateRef[] calcs,
                                        boolean detail, boolean rangeOnly)
   {
      boolean isCube = table.getName().startsWith(Assembly.CUBE_VS);

      ColumnSelection columns = table.getColumnSelection(false);
      boolean changed = false;

      for(int i = 0; i < calcs.length; i++) {
         boolean valid = isCube ? true : (detail == calcs[i].isBaseOnDetail());

         if(!valid) {
            continue;
         }

         // Only append Range@ calc fields in the cube path to avoid double-appending
         // detail calc fields that are already merged via SQL (Bug #73963 / Bug #73410).
         if(rangeOnly && !calcs[i].getName().startsWith("Range@")) {
            continue;
         }

         // clear the mirror table entity-prefixed calc_field
         // to avoid duplicates when adding the bare calc_field
         DataRef old = columns.getAttribute(calcs[i].getName());

         if(old != null) {
            columns.removeAttribute(old);
         }

         calcs[i].setVisible(true);
         columns.addAttribute((CalculateRef) calcs[i].clone());
         changed = true;
      }

      List<CalculateRef> calcsToProcess = rangeOnly
         ? Arrays.stream(calcs).filter(c -> c.getName().startsWith("Range@"))
            .collect(Collectors.toList())
         : Arrays.asList(calcs);
      changed = VSUtil.addCalcBaseRefs(columns, null, calcsToProcess) || changed;

      if(changed) {
         table.resetColumnSelection();
      }
   }

   /**
    * Fix user create aggregate ref's second dataref with columnselection.
    */
   protected void fixUserAggregateRef(AggregateRef aref, ColumnSelection columns) {
      DataRef ref2 = aref.getSecondaryColumn();

      if(ref2 != null) {
         ref2 = (ColumnRef) columns.getAttribute(ref2.getName());

         if(ref2 == null) {
            LOG.warn("Column not found: " + aref.getSecondaryColumn());
            throw new ColumnNotFoundException(Catalog.getCatalog().getString
               ("common.invalidTableColumn",
               aref.getSecondaryColumn()));
         }

         aref.setSecondaryColumn(ref2);
      }
   }

   // remove unused calc fields
   // since all calc fields are added to table in appendCalcField, regardless of whether
   // it's used. that will result the calc field being executed (in FormulaTableLens)
   // regardless of whether it's actually used. this function removes any calc field
   // that is not referenced anywhere in the output (column list or aggregate info).
   private void removeUnusedCalcFields(TableAssembly table) {
      isolateBaseTable(table);

      // need to run in a look since calc field referenced by removed calc field can only
      // be removed after the calc field has been removed.
      while(removeUnusedCalcField(table)) {
         // continue until no more to remove
      }
   }

   /**
    * Give a table bound to a worksheet table with detail calc fields its own copy of that
    * worksheet table, for the unused calc fields are removed from the table it mirrors. The
    * worksheet table is shared by the queries of all the requests on the viewsheet, and they
    * fetch their data at the same time (77867). The copy keeps the name of the worksheet table,
    * which the mirror finds it by and selection assemblies are bound to.
    */
   private void isolateBaseTable(TableAssembly table) {
      if(!(table instanceof MirrorTableAssembly)) {
         return;
      }

      Worksheet ws = table.getWorksheet();
      String base = ((MirrorTableAssembly) table).getAssemblyName();

      // a worksheet wrapper holds copies already. a mirrored viewsheet (V_) table is kept by
      // the mirror and not shared. the viewsheet table of the base table is itself shared,
      // only the copy of it bound to this query (ViewsheetSandbox.getBoundTable) is moved
      if(ws == null || ws instanceof WorksheetWrapper || base == null ||
         base.startsWith(Assembly.TABLE_VS) || table.getName().equals(Assembly.TABLE_VS + base))
      {
         return;
      }

      // a selection table holds the calc fields of the table it selects from (77915)
      String source = getViewsheet().getCalcFieldTable(base);
      CalculateRef[] calcs = getViewsheet().getCalcFields(source);

      if(calcs == null || Arrays.stream(calcs).noneMatch(CalculateRef::isBaseOnDetail)) {
         return;
      }

      // the wrapper copies the base table from the worksheet when the mirror looks it up. it
      // lists the assemblies of the worksheet too, so the mv transformation and the other code
      // that walks the assemblies of the table's worksheet see the same ones as before
      WorksheetWrapper wrapper = new WorksheetWrapper(ws, true);
      wrapper.addAssembly(table);
      TableAssembly child = ((MirrorTableAssembly) table).getTableAssembly();

      if(child == null) {
         return;
      }

      // the base table holds the calc fields as the last of the concurrent queries left them,
      // which may have validated them for its own assembly. do again on the copy what this
      // query did to the base table (getVSTableAssembly, validateCalculateRef)
      appendCalcField(child, source, true, getViewsheet());

      if(base.equals(validatedTable)) {
         validateCalculateRef(wrapper, base);
      }
   }

   /**
    * Get the text of everything in a calc table that can use a column of its base table: the
    * bindings and the scripts of its cells, and the sort of its table.
    */
   private String getCalcTableUsedText(CalcTableVSAssembly calc, TableAssembly table) {
      StringBuilder text = new StringBuilder();
      TableLayout layout =
         ((inetsoft.uql.viewsheet.internal.CalcTableVSAssemblyInfo) calc.getInfo()).getTableLayout();

      if(layout != null) {
         for(CellBindingInfo cinfo : layout.getCellInfos(true)) {
            if(!(cinfo instanceof TableCellBindingInfo)) {
               continue;
            }

            TableCellBindingInfo tinfo = (TableCellBindingInfo) cinfo;
            text.append(';').append(tinfo.getValue());
            String second = BindingTool.getSecondFormula(tinfo.getFormula());

            if(second != null) {
               text.append(';').append(second);
            }

            TableCellBinding cell = tinfo.getCellBinding();

            if(cell != null && cell.getExpression() != null) {
               text.append(';').append(cell.getExpression());
            }
         }
      }

      SortInfo sinfo = table.getSortInfo();

      if(sinfo != null) {
         for(SortRef sort : sinfo.getSorts()) {
            text.append(';').append(sort.getName());
         }
      }

      return text.toString();
   }

   private static void removePassThrough(ColumnSelection cols, String name) {
      for(int i = cols.getAttributeCount() - 1; i >= 0; i--) {
         DataRef col = cols.getAttribute(i);

         if(name.equals(col.getName()) || name.equals(col.getAttribute())) {
            cols.removeAttribute(i);
         }
      }
   }

   /**
    * Get the names of the hidden columns that only the private selection holds, with the
    * literal parts of a name built at run time joined, field['o' + 'k'] reads "ok".
    *
    * @return the names, or null if the private selection differs from the public one in
    *         another way (a selection), or a name is built from more than literals.
    */
   private static List<String> getHiddenExtraNames(ColumnSelection priv, ColumnSelection pub) {
      ColumnSelection visible = new ColumnSelection();
      List<String> names = new ArrayList<>();

      for(int i = 0; i < priv.getAttributeCount(); i++) {
         DataRef ref = priv.getAttribute(i);

         if(pub.getAttribute(ref.getName()) != null ||
            !(ref instanceof ColumnRef) || ((ColumnRef) ref).isVisible())
         {
            visible.addAttribute(ref);
         }
         else {
            String name = ref.getName().replaceAll("['\"]\\s*\\+\\s*['\"]", "");

            if(name.contains("'") || name.contains("\"") || name.contains("+")) {
               return null;
            }

            names.add(name);
         }
      }

      return visible.equals(pub) ? names : null;
   }

   private boolean removeUnusedCalcField(TableAssembly table) {
      // the structure of the table assembly is
      //   table - aggragetInfo and public columnSelection reflects whether field is used
      //   child (mirror) - column selection contains calc field (no aggregate)

      if(!(table instanceof MirrorTableAssembly)) {
         return false;
      }

      TableAssembly child = ((MirrorTableAssembly) table).getTableAssembly();
      ColumnSelection childPub = child.getColumnSelection(true);
      ColumnSelection childPriv = child.getColumnSelection(false);

      if(!child.getAggregateInfo().isEmpty()) {
         return false;
      }

      // should not have any selection. the hidden columns that only the private selection
      // holds are the base columns of the calc field expressions (VSUtil.addCalcBaseRefs),
      // a name built at run time, field['o' + 'k'], adds one that is no column of the table,
      // and they are not a selection (bug #81627)
      List<String> hiddenNames = getHiddenExtraNames(childPriv, childPub);

      if(hiddenNames == null) {
         return false;
      }

      ColumnSelection pubcols = table.getColumnSelection(true);
      ColumnSelection privcols = table.getColumnSelection(false);
      AggregateInfo ainfo = table.getAggregateInfo();
      // all columns used in table, including columns referenced from expression
      // the temporary crosstab of a freehand table is bound to every column like the table
      boolean calcTable = getAssembly() instanceof CalcTableVSAssembly || isCalcTableCrosstab();
      Set<String> detailCalcNames = !calcTable ? Collections.emptySet() :
         childPriv.stream()
            .filter(ref -> ref instanceof CalculateRef && ((CalculateRef) ref).isBaseOnDetail())
            .map(DataRef::getName).collect(Collectors.toSet());
      // the table of a calc table is bound to every column of its base table, so a detail
      // calc field appearing there says nothing about whether a cell uses it (bug #81627)
      String allCols = Stream.concat(childPriv.stream(), privcols.stream()
            .filter(ref -> !detailCalcNames.contains(ref.getAttribute())))
         .filter(ref -> ref instanceof ColumnRef)
         .map(ref -> ((ColumnRef) ref).getDataRef())
         .filter(Objects::nonNull)
         .map(ref -> ref instanceof ExpressionRef ? ((ExpressionRef) ref).getExpression()
               : ref.getAttribute())
         .collect(Collectors.joining(";"));

      // the columns read by a name built at run time are used by the calc fields
      for(String name : hiddenNames) {
         allCols += ";" + name;
      }

      if(getAssembly() instanceof CalcTableVSAssembly) {
         allCols += ";" + getCalcTableUsedText((CalcTableVSAssembly) getAssembly(), table);
      }

      // the conditions of the table, and the ones of the assembly that are applied to the
      // table after this pruning
      List<ConditionListWrapper> condLists = new ArrayList<>();
      condLists.add(table.getPreRuntimeConditionList());

      if(getAssembly() instanceof DynamicBindableVSAssembly) {
         condLists.add(((DynamicBindableVSAssembly) getAssembly()).getPreConditionList());
      }

      for(ConditionListWrapper conds : condLists) {
         if(conds == null) {
            continue;
         }

         for(int i = 0; i < conds.getConditionSize(); i += 2) {
            ConditionItem item = conds.getConditionItem(i);
            DataRef ref = AssetUtil.getBaseAttribute(item.getAttribute());

            if(ref instanceof DateRangeRef) {
               ref = ((DateRangeRef) ref).getDataRef();
            }

            // a calc field read only by an ordinary condition must stay, or the filter
            // silently disappears (bug #81627)
            if(ref != null) {
               allCols += ";" + ref.getAttribute();
            }

            // the same holds for a calc field compared on the right-hand side of a condition
            if(item.getXCondition() instanceof Condition) {
               for(DataRef valueRef : ((Condition) item.getXCondition()).getDataRefValues()) {
                  DataRef base = AssetUtil.getBaseAttribute(valueRef);

                  if(base instanceof DateRangeRef) {
                     base = ((DateRangeRef) base).getDataRef();
                  }

                  if(base != null) {
                     allCols += ";" + base.getAttribute();
                  }
               }
            }
         }
      }

      for(int i = childPriv.getAttributeCount() - 1; i >= 0; i--) {
         DataRef ref = childPriv.getAttribute(i);

         if(ref instanceof CalculateRef && ((CalculateRef) ref).isBaseOnDetail()) {
            CalculateRef calc = (CalculateRef) ref;

            boolean inSelection = !calcTable && usedInSelection(pubcols, calc);
            boolean inGroup = usedInGroup(ainfo, calc);
            boolean inAggregate = usedInAggregate(ainfo, calc);
            boolean inAllCols = allCols.contains(ref.getName());
            boolean inSelectionAssembly = usedInSelection(child.getName(), calc);
            // Bug #73729: preserve calc fields for crosstab dimensions
            boolean inCrosstabDim = usedInCrosstabDimension(calc);

            if(!inSelection && !inGroup && !inAggregate && !inAllCols &&
               !inSelectionAssembly && !inCrosstabDim)
            {
               pubcols.getAttribute(ref.getName());
               childPriv.removeAttribute(i);
               // the private selection can hold hidden columns, so its index is not the public one
               childPub.removeAttribute(childPub.getAttribute(ref.getName()));

               // the table of a calc table holds the column of the removed calc field too
               if(calcTable) {
                  removePassThrough(pubcols, ref.getName());
                  removePassThrough(privcols, ref.getName());
               }

               return true;
            }
         }
      }

      return false;
   }

   private boolean usedInSelection(ColumnSelection cols, CalculateRef calc) {
      final String name = calc.getName();

      if(cols.getAttribute(name) != null) {
         return true;
      }

      return cols.stream().anyMatch(col -> Objects.equals(col.getAttribute(), name));
   }

   private boolean usedInGroup(AggregateInfo ainfo, CalculateRef calc) {
      if(ainfo.containsGroup(calc)) {
         return true;
      }

      return Arrays.asList(ainfo.getGroups()).stream().anyMatch(group -> {
         if(!(group.getDataRef() instanceof ColumnRef) ||
            !(((ColumnRef) group.getDataRef()).getDataRef() instanceof DateRangeRef))
         {
            return false;
         }

         DateRangeRef range = (DateRangeRef) ((ColumnRef) group.getDataRef()).getDataRef();
         DataRef ref = range.getDataRef();

         if(ref != null && Tool.equals(ref.getAttribute(), calc.getName())) {
            return true;
         }

         return false;
      });
   }

   // Check if calc is used in any selection assembly.
   private boolean usedInSelection(String tblname, CalculateRef calc) {
      return getViewsheet().getSelectionAssemblyStream()
         .filter(vsobj -> vsobj.getTableNames().contains(tblname))
         .anyMatch(vsobj -> Arrays.stream(vsobj.getDataRefs())
            .anyMatch(ref -> Objects.equals(ref.getName(), calc.getName())));
   }

   private boolean usedInAggregate(AggregateInfo ainfo, CalculateRef calc) {
      if(ainfo.containsAggregate(calc)) {
         return true;
      }

      return Arrays.asList(ainfo.getAggregates()).stream().anyMatch(aref -> {
         if(aref == null || aref.getFormula() == null ||
            !aref.getFormula().isTwoColumns())
         {
            return false;
         }

         DataRef secondRef = aref.getSecondaryColumn();

         if(secondRef != null &&Tool.equals(secondRef.getAttribute(), calc.getName())) {
            return true;
         }

         return false;
      });
   }

   /**
    * Bug #73729: Check if calc field should be preserved for crosstab dimension use.
    *
    * For crosstab assemblies, keep all detail calc fields in the column selection.
    * This ensures they are available when used as row/column dimensions. The
    * pushDownAggregate() method in AbstractCrosstabVSAQuery needs to find these
    * CalculateRef instances to properly include calc field formulas in the query.
    */
   private boolean usedInCrosstabDimension(CalculateRef calc) {
      VSAssembly assembly = getAssembly();

      if(!(assembly instanceof CrosstabDataVSAssembly)) {
         return false;
      }

      // the temporary crosstab of a freehand table is built from the cells, so only the fields
      // its headers and aggregates name are used (bug #81627)
      if(isCalcTableCrosstab()) {
         return usedInCrosstabInfo(((CrosstabVSAssembly) assembly).getVSCrosstabInfo(), calc);
      }

      return true;
   }

   private boolean isCalcTableCrosstab() {
      VSAssembly assembly = getAssembly();
      return assembly instanceof CrosstabVSAssembly &&
         assembly.getName().startsWith(CalcTableVSAQuery.TEMP_ASSEMBLY_PREFIX);
   }

   private static boolean usedInCrosstabInfo(VSCrosstabInfo cinfo, CalculateRef calc) {
      if(cinfo == null) {
         return true;
      }

      List<DataRef> refs = new ArrayList<>();
      Stream.of(cinfo.getRowHeaders(), cinfo.getColHeaders(), cinfo.getAggregates())
         .filter(Objects::nonNull).forEach(arr -> refs.addAll(Arrays.asList(arr)));
      String name = calc.getName();

      for(DataRef ref : refs) {
         if(ref == null || Tool.equals(ref.getName(), name) ||
            Tool.equals(ref.getAttribute(), name))
         {
            return true;
         }

         if(ref instanceof VSAggregateRef) {
            DataRef second = ((VSAggregateRef) ref).getSecondaryColumn();

            if(second != null && Tool.equals(second.getAttribute(), name)) {
               return true;
            }

            // the aggregate of the temporary crosstab holds its second column by the value
            // only, the column itself is not set there (bug #82231)
            String secondValue = ((VSAggregateRef) ref).getSecondaryColumnValue();

            if(Tool.equals(secondValue, name)) {
               return true;
            }
         }
      }

      return false;
   }

   /**
    * Check if is shrink table.
    */
   public boolean isShrinkTable() {
      return shrink;
   }

   /**
    * Set whether shrink table.
    */
   public void setShrinkTable(boolean shrink) {
      this.shrink = shrink;
   }

   /**
    * Determines the cancelled state of the query.
    * @return  <tt>true</tt> if cancelled, <tt>false</tt> otherwise
    */
   protected boolean isCancelled() {
      QueryManager queryManager = box.getQueryManager(vname);
      return queryManager != null && queryManager.lastCancelled() > createdTime;
   }

   /**
    * Check if the data this query returned may have been cut short, i.e. its query manager
    * was cancelled after the query fetched its table. Only a query whose data is complete
    * when it is returned can tell. The reader of a table checks the table itself.
    * @param data the data returned by this query.
    */
   public boolean isDataCancelled(Object data) {
      return false;
   }

   /**
    * Check if the query manager was cancelled after this query started its fetch.
    */
   protected boolean isFetchCancelled() {
      QueryManager qmgr = fetchQueryManager;
      return qmgr != null && qmgr.getCancelCount() != fetchCancelCount;
   }

   /**
    * Check if every cancel of the query manager after this query started its fetch was done
    * by another query of the assembly starting, not by a user or by the sandbox.
    */
   public boolean isFetchCancelledByQuery() {
      QueryManager qmgr = fetchQueryManager;

      if(qmgr == null) {
         return false;
      }

      synchronized(qmgr) {
         return qmgr.getCancelCount() - fetchCancelCount <=
            qmgr.getQueryCancelCount() - fetchQueryCancelCount;
      }
   }

   /**
    * Replace all condition ref to self data ref so that mv can hit.
    */
   private void replaceConditionRef(TableAssembly table) {
      while(table instanceof MirrorTableAssembly) {
         String name = table.getName();

         // viewsheet created table?
         if(name.startsWith(Assembly.TABLE_VS)) {
            ColumnSelection sel = table.getColumnSelection();
            ConditionListWrapper wrapper = table.getPreRuntimeConditionList();
            wrapper = replaceRef(wrapper, sel);
            table.setPreRuntimeConditionList(wrapper);
            table = ((MirrorTableAssembly) table).getTableAssembly();
            continue;
         }

         break;
      }
   }

   private ConditionListWrapper replaceRef(ConditionListWrapper wrapper,
                                           ColumnSelection sel)
   {
      if(wrapper == null || wrapper.isEmpty()) {
         return wrapper;
      }

      ConditionList conds = wrapper.getConditionList();

      for(int i = 0; i < conds.getSize(); i += 2) {
         ConditionItem citem = conds.getConditionItem(i);
         DataRef ref = citem.getAttribute();
         DataRef ref2 = sel.findAttribute(ref);

         if(ref2 == null) {
            ref2 = sel.getAttribute(ref.getName());
         }

         // a condition on a column that is not a date range (e.g. a date comparison runtime
         // calc field WeekOfYear(Date) from a data tip) must not be bound to a same-named date
         // range column of this assembly, which holds different values (Bug #78446)
         if(isDateRangeColumn(ref2) && !isDateRangeColumn(ref)) {
            DataRef plain = findNonDateRangeColumn(sel, ref.getAttribute());

            if(plain != null) {
               ref2 = plain;
            }
         }

         if(ref2 != null) {
            citem.setAttribute(ref2);
         }
      }

      return wrapper;
   }

   /**
    * Check if the ref is a column of a date range (date level) of its base column.
    */
   private static boolean isDateRangeColumn(DataRef ref) {
      return ref instanceof ColumnRef && ((ColumnRef) ref).getDataRef() instanceof DateRangeRef;
   }

   /**
    * Find the column with the attribute that is not a date range column.
    */
   private static DataRef findNonDateRangeColumn(ColumnSelection sel, String attr) {
      for(int i = 0; i < sel.getAttributeCount(); i++) {
         DataRef col = sel.getAttribute(i);

         if(col instanceof ColumnRef && !isDateRangeColumn(col) &&
            Tool.equals(col.getAttribute(), attr))
         {
            return col;
         }
      }

      return null;
   }

   /**
    * Validate calculate ref.
    */
   protected void validateCalculateRef(Worksheet ws, String name) {
      validatedTable = name;

      // the calc fields of the base table are changed in place by concurrent queries under the
      // worksheet lock, see getVSTableAssembly (77867)
      synchronized(ws) {
         TableAssembly table = (TableAssembly) ws.getAssembly(name);

         if(table == null) {
            return;
         }

         ColumnSelection cols = table.getColumnSelection();
         cols.stream().filter(CalculateRef.class::isInstance)
            .forEach(c -> validateCalculateRef((CalculateRef) c));
      }
   }

   /**
    * Validate calculate ref.
    */
   protected void validateCalculateRef(CalculateRef ref) {
      ExpressionRef eref = (ExpressionRef) ref.getDataRef();
      String exp = eref.getExpression();

      if(exp == null || "".equals(exp.trim())) {
         return;
      }

      String exp0 = this instanceof ChartVSAQuery ? ".data" : ".value";
      exp = exp.contains(vname + exp0) ? "" : exp;
      eref.setExpression(exp);
   }

   /**
    * Check if is worksheet cube.
    */
   protected boolean isWorksheetCube() {
      return VSUtil.isWorksheetCube(getAssembly());
   }

   /**
    * Check whether to use metadata for editing.
    */
   public boolean isMetadata() {
      return meta;
   }

   /**
    * Set whether to use metadata for editing.
    */
   public void setMetadata(boolean meta) {
      this.meta = meta;
   }

   /**
    * Creates a table assembly for a table that is bound to a vs assembly
    *
    * @param assemblyName source assembly name
    */
   public TableAssembly createAssemblyTable(String assemblyName) throws Exception {
      return buildAssemblyTable(getAssemblyTableData(assemblyName));
   }

   /**
    * Fetches the data of the vs assembly a table is bound to. This is the step of
    * {@link #createAssemblyTable(String)} that executes the source assembly, which can
    * release and re-acquire the sandbox lock, so a caller that must build the table while
    * holding a monitor fetches the data first and builds the table with
    * {@link #buildAssemblyTable(AssemblyTableData)}. (77030)
    *
    * @param assemblyName source assembly name
    * @return the source data, or null if the name is null.
    */
   protected AssemblyTableData getAssemblyTableData(String assemblyName) throws Exception {
      if(assemblyName == null) {
         return null;
      }

      String boundName = assemblyName;
      String baseAssembly = getAssembly().getAbsoluteName();

      if(assemblyName.startsWith(Assembly.TABLE_VS_BOUND) && baseAssembly.contains(".")) {
         int idx = baseAssembly.lastIndexOf(".");
         String baseParent = baseAssembly.substring(0, idx + 1);
         assemblyName = Assembly.TABLE_VS_BOUND + baseParent + assemblyName.substring(15);
      }

      return new AssemblyTableData(boundName, assemblyName, box.getTableData(assemblyName));
   }

   /**
    * Creates a table assembly for a table that is bound to a vs assembly, from data fetched
    * by {@link #getAssemblyTableData(String)}. It does not execute any assembly.
    *
    * @param data the source data.
    */
   protected TableAssembly buildAssemblyTable(AssemblyTableData data) throws Exception {
      Viewsheet vs = getViewsheet();

      if(data == null || data.lens() == null) {
         return null;
      }

      String assemblyName = data.resolvedName();
      TableLens lens = data.lens();

      // meta data doesn't require all rows, which would cause conversion to calc problem
      if(meta) {
         lens = new MaxRowsTableLens(lens, 1);
      }

      Worksheet ws = box.getWorksheet();
      DataTableAssembly table = new DataTableAssembly(ws, assemblyName);
      table.setVisible(false);
      table.setData(lens);
      vs.getBaseWorksheet().addAssembly(table);

      // name should start with V_, otherwise PreAssetQuery.getAggregateInfo
      // will return empty
      String mname = Assembly.TABLE_VS + getAssembly().getName() + "_" + table.getName();
      MirrorTableAssembly mirror = new MirrorTableAssembly(ws, mname, table);
      // append calc fields
      VSAQuery.appendCalcField(mirror, table.getName(), true, vs);
      DynamicBindableVSAssembly dassembly = (DynamicBindableVSAssembly) getAssembly();

      // append conditions
      if(!"true".equals(mirror.getProperty("vs.cond"))) {
         ConditionList conds = dassembly.getPreConditionList();

         if(conds != null && !conds.isEmpty()) {
            ColumnSelection cols = mirror.getColumnSelection(false);
            conds = VSUtil.normalizeConditionList(cols, conds);
            conds.replaceVariables(box.getVariableTable());
            ConditionListWrapper pwrapper = mirror.getPreRuntimeConditionList();

            if(pwrapper != null && !pwrapper.isEmpty()) {
               List<ConditionList> list = new ArrayList<>();
               list.add(pwrapper.getConditionList());
               list.add(conds);
               conds = ConditionUtil.mergeConditionList(list, JunctionOperator.AND);
            }

            mirror.setPreRuntimeConditionList(conds);
         }

         appendDateComparisonConditions(mirror);
         mirror.setProperty("vs.cond", "true");
      }

      return mirror;
   }

   /**
    * Limit a table to the dates of the assembly's date comparison.
    */
   protected void appendDateComparisonConditions(TableAssembly table) {
      box.appendDateComparisonConditions(vname, table);
   }

   protected void checkMaxRowLimit(XTable data) {
      // add max row limit user message.
      if(data != null && box.getMode() == Viewsheet.SHEET_RUNTIME_MODE && getAssembly() != null) {
         VSEventUtil.addWarningText(data, box, getAssembly().getAbsoluteName(), true);
      }
   }

   /**
    * Check if the format contains dynamic value.
    */
   protected final boolean isDynamic(VSFormat vfmt) {
      List<DynamicValue> dvals = vfmt.getDynamicValues();

      for(DynamicValue dval : dvals) {
         if(VSUtil.isVariableValue(dval.getDValue()) ||
            VSUtil.isScriptValue(dval.getDValue()))
         {
            return true;
         }
      }

      return false;
   }

   /**
    * The data of the vs assembly a table is bound to, fetched by
    * {@link #getAssemblyTableData(String)}.
    *
    * @param boundName    the source assembly name as bound, before resolving it.
    * @param resolvedName the resolved name the data was fetched with, which names the table.
    * @param lens         the data, or null if the assembly has none.
    */
   protected record AssemblyTableData(String boundName, String resolvedName, TableLens lens) {
   }

   public static final ThreadLocal<Boolean> Q_CANCEL = new ThreadLocal<>();
   protected ViewsheetSandbox box;
   protected String vname;
   protected long createdTime;
   private QueryManager fetchQueryManager;
   private long fetchCancelCount;
   private long fetchQueryCancelCount;
   protected Locale locale;
   private Worksheet ws = null;
   private String validatedTable; // the base table whose calc fields this query validated
   private boolean shrink = true;
   private boolean meta = false;

   private static final Pattern TEMP_CALC_CROSSTAB_PATTERN = Pattern.compile("^" +
      CalcTableVSAQuery.TEMP_ASSEMBLY_PREFIX + "([\\s\\S]+)_Crosstab_[\\d]+$");
   // suffix of the reserved name of a hidden date range condition column, appended to a date
   // range name such as WeekOfYear(Date), which a calc field name can't hold (parentheses)
   private static final String CONDITION_COLUMN_SUFFIX = "__vscond__";
   private static final Logger LOG = LoggerFactory.getLogger(VSAQuery.class);
}
