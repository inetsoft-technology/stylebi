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
package inetsoft.web.service;

import inetsoft.web.composer.vs.objects.controller.VSObjectPropertyService;
import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.graph.data.BoxDataSet;
import inetsoft.report.*;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.execution.*;
import inetsoft.report.composition.graph.GraphTypeUtil;
import inetsoft.report.composition.graph.GraphUtil;
import inetsoft.report.filter.*;
import inetsoft.report.internal.binding.BaseField;
import inetsoft.report.internal.binding.Field;
import inetsoft.report.internal.table.RuntimeCalcTableLens;
import inetsoft.report.internal.table.TableHighlightAttr;
import inetsoft.uql.ColumnSelection;
import inetsoft.uql.XCube;
import inetsoft.uql.asset.*;
import inetsoft.uql.erm.*;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.CrosstabVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.DateComparisonUtil;
import inetsoft.uql.viewsheet.internal.VSUtil;
import inetsoft.util.Tool;
import inetsoft.web.adhoc.model.FontInfo;
import inetsoft.web.binding.drm.DataRefModel;
import inetsoft.web.binding.service.DataRefModelFactoryService;
import inetsoft.web.composer.model.condition.ConditionUtil;
import inetsoft.web.composer.model.vs.*;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.awt.*;
import java.io.Serial;
import java.io.Serializable;
import java.security.Principal;
import java.util.*;
import java.util.List;
import java.util.function.BiConsumer;

@Component
public class HighlightService {
   @Autowired
   public HighlightService(
      ViewsheetService viewsheetService,
      DataRefModelFactoryService dataRefModelFactoryService)
   {
      this.viewsheetService = viewsheetService;
      this.dataRefModelFactoryService = dataRefModelFactoryService;
   }

   /**
    * For stack measure, the text value is the total of all measures so instead of defining
    * condition on individual measure, we define the conditions for the top measure and
    * name it 'Total'.
    */
   public static void processStackMeasures(ChartDescriptor desc, ChartInfo info,
                                           ColumnSelection colsel, String aggr)
   {
      if(GraphTypeUtil.isStackMeasures(info, desc) && desc.getPlotDescriptor().isStackValue()) {
         ChartRef[] yrefs = info.getYFields();
         ChartRef[] xrefs = info.getXFields();
         String topMeasure = getTopMeasure(yrefs, info);

         if(topMeasure == null) {
            topMeasure = getTopMeasure(xrefs, info);
         }

         // if defining highlight on middle measure (the top measure is missing at this point),
         // should not use 'Total', just the measure itself. (61316)
         if(!Objects.equals(topMeasure, aggr)) {
            return;
         }

         for(int i = colsel.getAttributeCount() - 1; i >= 0; i--) {
            DataRef ref = colsel.getAttribute(i);

            if(GraphUtil.isMeasure(info.getFieldByName(ref.getName(), false))) {
               if(ref.getName().equals(topMeasure)) {
                  if(ref instanceof BaseField) {
                     ((BaseField) ref).setView("Total");
                  }
                  else if(ref instanceof ColumnRef) {
                     ((ColumnRef) ref).setView("Total");
                  }
               }
               else {
                  colsel.removeAttribute(i);
               }
            }
         }
      }
   }

   public static void processBoxplot(ChartInfo info, ColumnSelection colsel) {
      if(GraphTypes.isBoxplot(info.getRTChartType())) {
         List<XAggregateRef> yrefs = GraphUtil.getMeasures(info.getYFields());

         if(yrefs.isEmpty()) {
            yrefs = GraphUtil.getMeasures(info.getXFields());
         }

         for(XAggregateRef yref : yrefs) {
            String name = yref.getName();
            colsel.addAttribute(new ColumnRef(new AttributeRef(BoxDataSet.MAX_PREFIX + name)));
            colsel.addAttribute(new ColumnRef(new AttributeRef(BoxDataSet.Q75_PREFIX + name)));
            colsel.addAttribute(new ColumnRef(new AttributeRef(BoxDataSet.MEDIUM_PREFIX + name)));
            colsel.addAttribute(new ColumnRef(new AttributeRef(BoxDataSet.Q25_PREFIX + name)));
            colsel.addAttribute(new ColumnRef(new AttributeRef(BoxDataSet.MIN_PREFIX + name)));
         }
      }
   }

   private static String getTopMeasure(ChartRef[] yrefs, ChartInfo info) {
      String topMeasure = null;
      // in a multi-style chart, if a measure has a aesthetic dim while the other doesn't,
      // the one with aesthetic is always on top due to the sorting in IntervalElement
      // (null is sorted first). (61327)
      boolean requireTextField = info.isMultiStyles() &&
         Arrays.stream(yrefs).anyMatch(y -> hasGroup(y));

      for(int i = yrefs.length - 1; i >= 0; i--) {
         if(GraphUtil.isMeasure(yrefs[i]) && (!requireTextField || hasGroup(yrefs[i]))) {
            topMeasure = yrefs[i].getFullName();
            break;
         }
      }

      return topMeasure;
   }

   private static boolean hasGroup(ChartRef y) {
      if(y instanceof ChartAggregateRef) {
         ChartAggregateRef aggr = (ChartAggregateRef) y;
         return Arrays.stream(new AestheticRef[]{ aggr.getTextField() , aggr.getColorField(), aggr.getShapeField(), aggr.getSizeField() })
            .filter(a -> a != null && a.getDataRef() instanceof ChartDimensionRef)
            .filter(a -> !a.getFullName().equals(y.getFullName()))
            .count() > 0;
      }

      return false;
   }

   public HighlightModel convertHighlightToModel(Highlight highlight) {
      HighlightModel model = new HighlightModel();
      model.setName(highlight.getName());
      model.setForeground(highlight.getForeground() != null ?
         "#" + Tool.colorToHTMLString(highlight.getForeground()) : "");
      model.setBackground(highlight.getBackground() != null ?
         "#" + Tool.colorToHTMLString(highlight.getBackground()) : "");
      FontInfo fontInfo = new FontInfo();
      Font font = highlight.getFont();

      if(font != null) {
         fontInfo = new FontInfo(font);
      }

      model.setFontInfo(fontInfo);
      VSConditionDialogModel vsConditionDialogModel = new VSConditionDialogModel();
      vsConditionDialogModel.setConditionList(
         ConditionUtil.fromConditionListToModel(highlight.getConditionGroup(),
            dataRefModelFactoryService));
      model.setVsConditionDialogModel(vsConditionDialogModel);

      return model;
   }

   public Highlight convertModelToHighlight(HighlightModel highlightModel,
                                            Principal principal) throws Exception
   {
      return convertModelToHighlight(highlightModel, principal, false);
   }

   public Highlight convertModelToHighlight(HighlightModel highlightModel,
      Principal principal, boolean aggUseAggField) throws Exception
   {
      Highlight highlight = new TextHighlight();
      highlight.setName(highlightModel.getName());
      highlight.setForeground(Tool.getColorFromHexString(
         getColorHexString(highlightModel.getForeground())));
      highlight.setBackground(Tool.getColorFromHexString(
         getColorHexString(highlightModel.getBackground())));
      highlight.setConditionGroup(ConditionUtil.fromModelToConditionList(
         highlightModel.getVsConditionDialogModel().getConditionList(), null,
         viewsheetService, principal, null, null, aggUseAggField));

      FontInfo fontInfo = highlightModel.getFontInfo();
      Font font = null;

      if(fontInfo != null) {
         font = fontInfo.toFont();
      }

      highlight.setFont(font);

      return highlight;
   }

   public static String getColorHexString(String color) {
      return VSObjectPropertyService.getColorHexString(color);
   }

   public void getRowHighlight(
      TableHighlightAttr hattr, List<HighlightModel> highlightModelList, HighlightDialogModel model,
      TableDataPath dataPath, String tableName, DataRefModel[] fields)
   {
      // A table with no bound data has no cell at (0,0), so VSTableLens.getTableDataPath returns
      // null and there is no row path to derive. Callers that reach the dialog through the UI
      // always have a real cell; a programmatic caller asking for a whole-assembly view of a not-yet-bound
      // table does not, and dereferencing here surfaced as a raw HTTP 500 with an unhandled NPE
      // rather than an empty highlight list. No data path means no row highlights to report.
      if(dataPath == null) {
         return;
      }

      TableDataPath rowPath = new TableDataPath(dataPath.getLevel(), dataPath.getType());
      HighlightGroup rows = hattr.getHighlight(rowPath);

      if(rows != null && !rows.isEmpty()) {
         for(String name : rows.getNames()) {
            Highlight cellHighlight = rows.getHighlight(name);
            HighlightModel highlightModel = convertHighlightToModel(cellHighlight);
            highlightModel.setApplyRow(true);
            VSConditionDialogModel vsConditionDialogModel =
               highlightModel.getVsConditionDialogModel();
            vsConditionDialogModel.setTableName(tableName);
            vsConditionDialogModel.setFields(fields);
            highlightModelList.add(highlightModel);
         }
      }

      // @by yiyangliang, for bug #19386
      // get the list of highlight names that are used in other cells.
      // when user enables "apply to row" on a highlight, its name will be checked against
      // this list to make sure that there are no duplicate names in other cells on the
      // same row.
      Enumeration dataPaths = hattr.getAllDataPaths();
      Set<String> set = new HashSet<>();

      while(dataPaths.hasMoreElements()) {
         TableDataPath dPath = (TableDataPath) dataPaths.nextElement();

         if(!dPath.equals(dataPath) && dPath.getType() == dataPath.getType()
            && !dPath.isRow())
         {
            String[] names = hattr.getHighlight(dPath).getNames();
            Arrays.stream(names).forEach((highlightName)-> set.add(highlightName));
         }
      }

      if(set.size() > 0) {
         model.setUsedHighlightNames(set.toArray(new String[0]));
      }
   }


   public void applyToRowHighlight(TableHighlightAttr hAttr, TableDataPath path,
                                    HighlightModel[] highlights, Principal principal)
      throws Exception
   {
      TableDataPath rowPath = new TableDataPath(path.getLevel(), path.getType());
      HighlightGroup rows = hAttr.getHighlight(rowPath);
      rows = rows == null ? new HighlightGroup() : rows;
      rows.removeHighlights(HighlightGroup.DEFAULT_LEVEL);

      for(HighlightModel highlightModel : highlights) {
         if(highlightModel.isApplyRow()) {
            rows.addHighlight(highlightModel.getName(),
                              convertModelToHighlight(highlightModel, principal));
         }
      }

      hAttr.setHighlight(rowPath, rows);
   }

   /**
    * Fix the datatype of the target column ref.
    *
    * For dategroup DateRangeRef, should use the original datatype in condition.
    */
   public void fixColumnDataType(DataRef ref) {
      if(!(ref instanceof ColumnRef) || !(((ColumnRef) ref).getDataRef() instanceof DateRangeRef)) {
         return;
      }

      DateRangeRef rangeRef = (DateRangeRef) ((ColumnRef) ref).getDataRef();
      String originalType = rangeRef.getOriginalType();

      if(rangeRef.getDateOption() == DateRangeRef.NONE_INTERVAL &&
         !StringUtils.isEmpty(originalType))
      {
         ((ColumnRef) ref).setDataType(originalType);
      }
      else {
         ((ColumnRef) ref).setDataType(
            DateRangeRef.getDataType(rangeRef.getDateOption(), originalType));
      }
   }

   /**
    * Get data refs available for the assembly. Called from highlight and hyperlink dialogs
    * to get available fields.
    *
    * @param rvs        the Runtime Viewsheet instance
    * @param assembly   the VS Assembly
    * @param row        the selected row
    * @param col        the selected col
    * @param dpath      the table data path for table assemblies
    * @param colName    the selected column name
    * @return  List of available data refs
    * @throws Exception if failed to get data refs
    */
   public List<DataRef> getRefsForVSAssembly(RuntimeViewsheet rvs, VSAssembly assembly, int row,
                                             int col, TableDataPath dpath, String colName,
                                             boolean isHighlight)
      throws Exception
   {
      return getRefsForVSAssembly(rvs, assembly, row, col, dpath, colName, isHighlight, false);
   }

   /**
    * Get data refs available for the assembly. Called from highlight and hyperlink dialogs
    * to get available fields.
    *
    * @param rvs        the Runtime Viewsheet instance
    * @param assembly   the VS Assembly
    * @param row        the selected row
    * @param col        the selected col
    * @param dpath      the table data path for table assemblies
    * @param colName    the selected column name
    * @param applyDiscrete whether to apply discrete for aggregate.
    * @return  List of available data refs
    * @throws Exception if failed to get data refs
    */
   public List<DataRef> getRefsForVSAssembly(RuntimeViewsheet rvs, VSAssembly assembly, int row,
                                             int col, TableDataPath dpath, String colName,
                                             boolean isHighlight, boolean applyDiscrete)
      throws Exception
   {
      List<DataRef> fieldList = new ArrayList<>();
      Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();

      if(box.isEmpty()) {
         return fieldList;
      }

      if(assembly instanceof CrosstabVSAssembly) {
         VSCrosstabInfo info = ((CrosstabVSAssembly) assembly).getVSCrosstabInfo();
         Object data = box.get().getData(assembly.getAbsoluteName());

         if(data instanceof TableLens) {
            Field[] fields = TableHighlightAttr.getAvailableFields((TableLens) data, dpath);
            addCrosstabRefs(info, fields, isHighlight, fieldList, null);
         }
      }
      else if(assembly instanceof TableVSAssembly) {
         Object data = box.get().getData(assembly.getAbsoluteName());
         boolean iscrosstab = false;

         if(data instanceof TableLens) {
            TableLens table = (TableLens) data;
            iscrosstab = table.getDescriptor().getType() == TableDataDescriptor.CROSSTAB_TABLE;
            boolean vsAssemblyBinding = VSUtil.isVSAssemblyBinding(assembly);

            while(!iscrosstab && table instanceof TableFilter && !vsAssemblyBinding) {
               table = ((TableFilter) table).getTable();

               if(table.getDescriptor().getType() == TableDataDescriptor.CROSSTAB_TABLE) {
                  iscrosstab = true;
               }
            }

            if(iscrosstab || vsAssemblyBinding) {
               Field[] fields = vsAssemblyBinding ?
                  TableHighlightAttr.getAvailableFields(table, row, col) :
                  TableHighlightAttr.getAvailableFields((TableLens) data, dpath);

               if(fields != null && fields.length > 0) {
                  fieldList.addAll(Arrays.asList(fields));
               }
            }
         }

         if(fieldList.isEmpty()) {
            if(!iscrosstab) {
               ColumnSelection cols = VSUtil.getBaseColumns(assembly, true);
               VSUtil.mergeColumnAlias(cols, ((TableVSAssembly)assembly).getColumnSelection());

               for(int i = 0; i < cols.getAttributeCount(); i++) {
                  fieldList.add(cols.getAttribute(i));
               }
            }
            else {
               Worksheet ws = box.get().getWorksheet();
               AbstractTableAssembly tassembly = (AbstractTableAssembly)
                  ws.getAssembly(assembly.getTableName());

               if(tassembly.isAggregate()) {
                  ColumnSelection columns = tassembly.getColumnSelection(true);
                  columns = VSUtil.getVSColumnSelection(columns);

                  for(int i = 0; i < columns.getAttributeCount(); i++) {
                     fieldList.add(columns.getAttribute(i));
                  }
               }
               else {
                  DataVSAQuery query = (DataVSAQuery) VSAQuery.
                     createVSAQuery(box.get(), assembly, DataMap.NORMAL);
                  ColumnSelection columns;
                  columns = query.getDefaultColumnSelection();
                  columns = VSUtil.getVSColumnSelection(columns);

                  for(int i = 0; i < columns.getAttributeCount(); i++) {
                     fieldList.add(columns.getAttribute(i));
                  }
               }
            }
         }
      }
      else if(assembly instanceof CalcTableVSAssembly) {
         TableLens table = (TableLens) box.get().getData(assembly.getAbsoluteName());
         Field[] fields = TableHighlightAttr.getAvailableFields(table, row, col);

         if(fields != null && fields.length > 0) {
            for(Field field : fields) {
               if(!fieldList.contains(field)) {
                  fieldList.add(field);
               }
            }
         }
      }
      else if(assembly instanceof ChartVSAssembly) {
         ChartVSAssemblyInfo assemblyInfo = (ChartVSAssemblyInfo) assembly.getVSAssemblyInfo();
         SourceInfo sourceInfo = assemblyInfo.getSourceInfo();
         String ctype = sourceInfo == null ? null :
            VSUtil.getCubeType(sourceInfo.getPrefix(), sourceInfo.getSource());
         VSChartInfo chartInfo = assemblyInfo.getVSChartInfo();
         ColumnSelection columns = GraphUtil.createViewColumnSelection(chartInfo, colName,
                                                                       applyDiscrete, assemblyInfo.getChartDescriptor());
         columns = sortColumns(columns, ctype);

         for(int i = 0; i < columns.getAttributeCount(); i++) {
            fieldList.add(columns.getAttribute(i));
         }
      }

      return fieldList;
   }

   /**
    * The crosstab branch of {@link #getRefsForVSAssembly}: adds the refs listed for the lens
    * {@code fields} of one cell. {@code sources}, when not null, is told the runtime ref each
    * listed ref was produced from (null for a grand total header), so a caller can classify the
    * listed names without re-deriving them.
    */
   private void addCrosstabRefs(VSCrosstabInfo info, Field[] fields, boolean isHighlight,
                                List<DataRef> fieldList, BiConsumer<DataRef, DataRef> sources)
   {
      if(fields == null || fields.length == 0) {
         return;
      }

      DataRef[] cheaders = info.getRuntimeColHeaders();
      DataRef[] rheaders = isHighlight ?
         info.getRuntimeRowHeaders() : info.getPeriodRuntimeRowHeaders();
      XDimensionRef[] dcTempGroups = info.getDcTempGroups();
      DataRef[] aggregates = info.getRuntimeAggregates();

      for(int i = 0; !isHighlight && i < fields.length; i++) {
         String name = fields[i].getName();

         if(name.equals(CrossTabFilter.ROW_GRAND_TOTAL_HEADER) ||
            name.equals(CrossTabFilter.COL_GRAND_TOTAL_HEADER))
         {
            AttributeRef attr = new AttributeRef(null, name);
            attr.setDataType(fields[i].getDataType());
            addRef(fieldList, sources, attr, null);
         }
      }

      for(DataRef rheader : rheaders) {
         DataRef ref = getDimensionColumnRef(rheader);

         for(Field f : fields) {
            if(isSameField(ref, f)) {
               addRef(fieldList, sources, ref, rheader);
               break;
            }
         }
      }

      for(DataRef cheader : cheaders) {
         DataRef ref = getDimensionColumnRef(cheader);

         for(Field f : fields) {
            if(isSameField(ref, f)) {
               addRef(fieldList, sources, ref, cheader);
               break;
            }
         }
      }

      for(DataRef tempGroup : dcTempGroups) {
         DataRef ref = getDimensionColumnRef(tempGroup);

         for(Field f : fields) {
            if(isSameField(ref, f)) {
               addRef(fieldList, sources, ref, tempGroup);
               break;
            }
         }
      }

      for(DataRef aggregate : aggregates) {
         DataRef ref = getAggregateColumn(aggregate);

         for(Field f : fields) {
            if(isSameField(ref, f, true)) {
               if(fieldList.contains(f)) {
                  continue;
               }

               addRef(fieldList, sources, f, aggregate);
               break;
            }
         }
      }
   }

   private static void addRef(List<DataRef> fieldList, BiConsumer<DataRef, DataRef> sources,
                              DataRef listed, DataRef source)
   {
      fieldList.add(listed);

      if(sources != null) {
         sources.accept(listed, source);
      }
   }

   /**
    * The crosstab fields a highlight at {@code dpath} lists only because of the active date
    * comparison, classified in the names {@link #getRefsForVSAssembly} lists (which a highlight
    * condition is resolved against), never in the runtime refs' own full names: live, a pushed-down
    * derived aggregate is {@code Change ...: Sum(Sum(X))} while its listed lens field is
    * {@code Change ...: Sum(X).1}.
    *
    * @see #getDateComparisonFields(CrosstabVSAssemblyInfo, Field[])
    */
   public DateComparisonFields getDateComparisonFields(RuntimeViewsheet rvs, VSAssembly assembly,
                                                       TableDataPath dpath)
      throws Exception
   {
      Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();

      if(!(assembly instanceof CrosstabVSAssembly) || box.isEmpty() || dpath == null) {
         return DateComparisonFields.NONE;
      }

      Object data = box.get().getData(assembly.getAbsoluteName());

      if(!(data instanceof TableLens)) {
         return DateComparisonFields.NONE;
      }

      return getDateComparisonFields((CrosstabVSAssemblyInfo) assembly.getVSAssemblyInfo(),
                                     TableHighlightAttr.getAvailableFields((TableLens) data, dpath));
   }

   /**
    * Replays the crosstab producer over the lens {@code fields} and classifies each listed name by
    * the runtime ref it was produced from:
    * <ul>
    *   <li>an aggregate is derived when it carries the comparison's calculator (the one on the
    *   comparison's own runtime aggregate refs). {@code CrosstabDcProcessor.updateRuntimeAggregates}
    *   clears the design calculator of the aggregates it keeps, so a running total is not one;</li>
    *   <li>a dimension (header or comparison temp group) is derived when the comparison created or
    *   re-leveled it (its listed name is one of the comparison's own runtime dimension refs' or
    *   temp groups') and the design binding does not list that name. This catches a re-leveled
    *   date dimension (Month to MonthOfYear) and an inserted period dimension, and leaves alone a
    *   design dimension the comparison kept, and a runtime header the comparison did not make.</li>
    * </ul>
    *
    * <p>A listed name whose classification would depend on the producer's matching order is reported
    * as ambiguous rather than defaulted to "not derived": another runtime aggregate with the
    * opposite verdict also matches its lens field; two sources list the same name; or it is a base
    * aggregate matched through the {@code ".N"} suffix while some comparison aggregate was matched to
    * no lens field at all.
    *
    * <p>Nothing is derived without an applied comparison, so a design calculator such as a running
    * total is never refused here.
    */
   public DateComparisonFields getDateComparisonFields(CrosstabVSAssemblyInfo assemblyInfo,
                                                       Field[] fields)
   {
      if(!DateComparisonUtil.appliedDateComparison(assemblyInfo)) {
         return DateComparisonFields.NONE;
      }

      VSCrosstabInfo info = assemblyInfo.getVSCrosstabInfo();
      DataRef[] aggregates = info.getRuntimeAggregates();
      Set<String> comparisonDims = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
      Set<String> designDims = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
      List<Calculator> comparisonCalcs = new ArrayList<>();

      for(DataRef ref : info.getRuntimeDateComparisonRefs()) {
         if(ref instanceof VSAggregateRef && ((VSAggregateRef) ref).getCalculator() != null) {
            comparisonCalcs.add(((VSAggregateRef) ref).getCalculator());
         }
         else if(ref instanceof XDimensionRef) {
            comparisonDims.add(getDimensionColumnRef(ref).getName());
         }
      }

      for(DataRef ref : info.getDcTempGroups()) {
         comparisonDims.add(getDimensionColumnRef(ref).getName());
      }

      for(DataRef[] headers : new DataRef[][] { info.getRowHeaders(), info.getColHeaders() }) {
         for(DataRef ref : headers == null ? new DataRef[0] : headers) {
            // a design dimension the last update could not resolve has no listed name
            if(ref instanceof VSDimensionRef && ((VSDimensionRef) ref).getDataRef() != null) {
               designDims.add(getDimensionColumnRef(ref).getName());
            }
         }
      }

      Map<String, Boolean> verdicts = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
      Set<String> ambiguous = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
      Set<DataRef> paired = Collections.newSetFromMap(new IdentityHashMap<>());
      Set<String> suffixPaired = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
      Set<String> dimensionNames = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);

      addCrosstabRefs(info, fields, true, new ArrayList<>(), (listed, source) -> {
         String name = listed.getName();

         if(name == null) {
            return;
         }

         boolean derived;

         if(source instanceof VSAggregateRef) {
            derived = isComparisonAggregate(source, comparisonCalcs);
            paired.add(source);

            if(!derived && !isSameField(getAggregateColumn(source), listed)) {
               suffixPaired.add(name);
            }

            for(DataRef other : aggregates) {
               if(other != source && isComparisonAggregate(other, comparisonCalcs) != derived &&
                  isSameField(getAggregateColumn(other), listed, true))
               {
                  ambiguous.add(name);
               }
            }
         }
         else {
            derived = source != null && comparisonDims.contains(name) && !designDims.contains(name);

            if(derived) {
               dimensionNames.add(name);
            }
         }

         Boolean previous = verdicts.put(name, derived);

         if(previous != null && previous != derived) {
            ambiguous.add(name);
         }
      });

      // A comparison aggregate that took no lens field: its column is listed under some other
      // aggregate's name, and only a ".N" match could have taken it.
      for(DataRef aggregate : aggregates) {
         if(isComparisonAggregate(aggregate, comparisonCalcs) && !paired.contains(aggregate)) {
            ambiguous.addAll(suffixPaired);
            break;
         }
      }

      Set<String> derived = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
      Set<String> dimensions = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
      verdicts.forEach((name, isDerived) -> {
         if(isDerived && !ambiguous.contains(name)) {
            derived.add(name);

            if(dimensionNames.contains(name)) {
               dimensions.add(name);
            }
         }
      });

      return new DateComparisonFields(derived, ambiguous, dimensions);
   }

   /**
    * Whether {@code ref} carries the comparison's own calculator. Not any calculator: the
    * aggregate pushdown ({@code AbstractCrosstabVSAQuery}) gives a base aggregate with a percentage
    * option a {@code PercentCalc} after the comparison has run.
    */
   private static boolean isComparisonAggregate(DataRef ref, List<Calculator> comparisonCalcs) {
      if(!(ref instanceof VSAggregateRef) || ((VSAggregateRef) ref).getCalculator() == null) {
         return false;
      }

      Calculator calc = ((VSAggregateRef) ref).getCalculator();
      return comparisonCalcs.stream().anyMatch(c -> c == calc || c.equals(calc));
   }

   /**
    * Listed field names a crosstab lists only because of the active date comparison, and those
    * that cannot be classified either way. Matched case-insensitively, the way
    * {@code ConditionVocabulary} resolves field names.
    *
    * <p>A plain {@code Serializable} class with lower-cased names in {@code HashSet}s, not a
    * record or a comparator-ordered set: it is returned through a {@code @ClusterProxyMethod},
    * and Ignite's binary marshaller can neither marshal a record on JDK 21 nor be relied on to
    * bring a {@code TreeSet}'s comparator back.
    */
   public static final class DateComparisonFields implements Serializable {
      public static final DateComparisonFields NONE =
         new DateComparisonFields(Collections.emptySet(), Collections.emptySet());

      public DateComparisonFields(Collection<String> derived, Collection<String> ambiguous) {
         this(derived, ambiguous, Collections.emptySet());
      }

      public DateComparisonFields(Collection<String> derived, Collection<String> ambiguous,
                                  Collection<String> dimensions)
      {
         this.derived = lowerCase(derived);
         this.ambiguous = lowerCase(ambiguous);
         this.dimensions = lowerCase(dimensions);
      }

      public boolean isEmpty() {
         return derived.isEmpty() && ambiguous.isEmpty();
      }

      /** Whether {@code field} names a field listed only because of the comparison. */
      public boolean isDerived(String field) {
         return field != null && derived.contains(field.toLowerCase());
      }

      /** Whether {@code field} names a field that cannot be told apart from a derived one. */
      public boolean isAmbiguous(String field) {
         return field != null && ambiguous.contains(field.toLowerCase());
      }

      /** Whether {@code field} names a derived field that is a dimension, not a measure. */
      public boolean isDimension(String field) {
         return field != null && dimensions.contains(field.toLowerCase());
      }

      /** The derived names, lower-cased, that are dimensions rather than measures. */
      public Set<String> getDimensions() {
         return Collections.unmodifiableSet(dimensions);
      }

      private static HashSet<String> lowerCase(Collection<String> names) {
         HashSet<String> lower = new HashSet<>();

         for(String name : names) {
            if(name != null) {
               lower.add(name.toLowerCase());
            }
         }

         return lower;
      }

      @Serial
      private static final long serialVersionUID = 1L;
      private final HashSet<String> derived;
      private final HashSet<String> ambiguous;
      private final HashSet<String> dimensions;
   }

   public List<String> getNamedGroupFields(RuntimeCalcTableLens table, List<DataRef> fields) {
      List<String> namedGroupFields = new ArrayList<>();
      TableLayout layout = table.getElement().getTableLayout();

      for(int i = 0; i < fields.size(); i++) {
         if(fields.get(i) == null) {
            continue;
         }

         String fieldName = fields.get(i).getName();
         Point pos = table.getCellLocation(fieldName);
         int row = pos.y;
         int col = pos.x;
         CellBinding binding = layout.getCellBinding(row, col);

         if(binding.getBType() != TableCellBinding.GROUP) {
            continue;
         }

         if(binding.getType() == TableCellBinding.BIND_FORMULA) {
            String formula = binding.getValue();

            if(formula == null || !formula.startsWith("mapList(")) {
               continue;
            }

            namedGroupFields.add(fieldName);
            continue;
         }

         TableCellBinding cellBinding = (TableCellBinding) binding;

         if(cellBinding.getOrderInfo(false) != null &&
            cellBinding.getOrderInfo(false).getRealNamedGroupInfo() != null)
         {
            namedGroupFields.add(fieldName);
         }
      }

      return namedGroupFields;
   }

   /**
    * Gets the correct group column reference for date range columns, Called from highlight.
    * @param ref the base ref.
    * @return the correct header ref.
    */
   public DataRef getDimensionColumnRef(DataRef ref) {
      if(ref instanceof VSDimensionRef) {
         VSDimensionRef dref = (VSDimensionRef) ref;
         GroupRef gref = dref.createGroupRef(null);
         ColumnRef cref = (ColumnRef) gref.getDataRef();

         if(cref.getDataRef() instanceof DateRangeRef) {
            cref.setView(Tool.localize(cref.toView()));
            // @by davyc, DateRangeRef data type is number or timeinstant,
            //  so here use original type, otherwise for part option, condition
            //  editor will be error for time editor, in fact it is default
            // cref.setDataType(XSchema.DATE);
            cref.setDataType(cref.getDataRef().getDataType());
            ref = cref;
         }
         // fix bug1288617773137, and crosstab highlight
         else if(cref.getDataRef() instanceof NamedRangeRef) {
            ref = cref;
         }
         else {
            DataRef cdref = cref.getDataRef();

            // for cube ref, use correct data ref
            if((cdref.getRefType() & DataRef.CUBE) != 0) {
               String attr = dref.getFullName();
               attr = VSCubeTableLens.getDisplayFullValue(attr);
               AttributeRef attrref = new AttributeRef(null, attr);
               attrref.setDataType(cdref.getDataType());
               attrref.setRefType(cdref.getRefType());
               cref.setDataRef(attrref);
               ref = cref;
            }
         }
      }

      return ref;
   }

   private boolean isSameField(DataRef ref1, DataRef ref2) {
      return isSameField(ref1, ref2, false);
   }

   private boolean isSameField(DataRef ref1, DataRef ref2, boolean isAggregate) {
      if(ref1 == null || ref2 == null) {
         return false;
      }

      if(ref1.equals(ref2)) {
         return true;
      }

      String refName1 = getDataRefName(ref1);
      String refName2 = getDataRefName(ref2);

      if(isAggregate) {
         if(Tool.isEmptyString(refName1) || Tool.isEmptyString(refName2)) {
            return false;
         }

         if(refName2.startsWith(refName1 + ".") ) {
            return refName2.substring(refName1.length() + 1).matches("\\d+");
         }
      }

      return Tool.equals(refName1, refName2);
   }

   private String getDataRefName(DataRef ref) {
      String name = ref.getName();

      if(ref instanceof ColumnRef && ((ColumnRef) ref).getDataRef() instanceof DateRangeRef) {
         DateRangeRef dataRef = (DateRangeRef) ((ColumnRef) ref).getDataRef();
         name = dataRef.getDateOption() == DateRangeRef.NONE_INTERVAL ? dataRef.getDataRef().getName() : name;
      }

      return name;
   }

   /**
    * Add aggregate column.
    */
   private DataRef getAggregateColumn(DataRef dref) {
      VSAggregateRef aggr = (VSAggregateRef) dref;
      DataRef ref = aggr.getDataRef();

      if(ref instanceof ColumnRef) {
         ColumnRef col2 = (ColumnRef) ref;
         DataRef bref = col2.getDataRef();

         if(bref instanceof AliasDataRef || bref instanceof AttributeRef) {
            int refType = bref.getRefType();
            String field = bref.getAttribute();

            if(aggr.getCalculator() != null) {
               field = aggr.getFullName(field, null, aggr.getCalculator());
            }

            bref = new AttributeRef(field);
            ((AttributeRef) bref).setRefType(refType);
            col2 = (ColumnRef) col2.clone();
            col2.setDataRef(bref);
            col2.setView(dref.toView());
            ref = col2;
         }
         else if(bref instanceof ExpressionRef) {
            String field = bref.getAttribute();

            if(aggr.getCalculator() != null) {
               field = aggr.getFullName(field, null, aggr.getCalculator());
            }

            bref = (ExpressionRef) bref.clone();
            ((ExpressionRef) bref).setName(field);
            col2 = (ColumnRef) col2.clone();
            col2.setDataRef(bref);
            col2.setView(dref.toView());
            ref = col2;
         }

         AggregateFormula formula = aggr.getFormula();

         if(formula != null && formula.getDataType() != null) {
            col2.setDataType(formula.getDataType());
         }
      }

      return ref;
   }

   /**
    * Sort the columns by name. For Chart GetChartColumnsEvent
    */
   private ColumnSelection sortColumns(ColumnSelection cols, String ctype) {
      List<DataRef> list = new ArrayList<>();

      for(int i = 0; i < cols.getAttributeCount(); i++) {
         DataRef ref = cols.getAttribute(i);

         if(ref instanceof ColumnRef) {
            String view = ((ColumnRef) ref).getView();
            ColumnRef column = ((ColumnRef) ref).getDataRef() instanceof DateRangeRef ||
               ((ColumnRef) ref).getDataRef() instanceof NamedRangeRef
               ? ((ColumnRef) ref) : VSUtil.getVSColumnRef((ColumnRef) ref);

            if(view != null && (XCube.SQLSERVER.equals(ctype) &&
               (ref.getRefType() & DataRef.CUBE_MEASURE) ==
                  DataRef.CUBE_MEASURE ||
               cols.getProperty("View_" + view) != null))
            {
               column.setView(view);
            }

            list.add(column);
         }
      }

      list.sort(new VSUtil.DataRefComparator());
      cols.clear();

      for(DataRef ref : list) {
         cols.addAttribute(ref);
      }

      return cols;
   }

   private final DataRefModelFactoryService dataRefModelFactoryService;
   private final ViewsheetService viewsheetService;
}
