/*
 * This file is part of StyleBI.
 * Copyright (C) 2025  InetSoft Technology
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

package inetsoft.web.composer.vs.dialog;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.analytic.composition.event.VSEventUtil;
import inetsoft.cluster.*;
import inetsoft.graph.data.BoxDataSet;
import inetsoft.graph.data.SumDataSet;
import inetsoft.report.TableDataPath;
import inetsoft.report.TableLens;
import inetsoft.report.internal.Util;
import inetsoft.report.composition.*;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.composition.graph.GraphTypeUtil;
import inetsoft.report.composition.graph.GraphUtil;
import inetsoft.report.filter.CrossFilter;
import inetsoft.report.filter.Highlight;
import inetsoft.report.filter.HighlightGroup;
import inetsoft.report.internal.binding.Field;
import inetsoft.report.internal.table.RuntimeCalcTableLens;
import inetsoft.report.internal.table.TableHighlightAttr;
import inetsoft.sree.security.ResourceAction;
import inetsoft.uql.ColumnSelection;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.SourceInfo;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.util.Tool;
import inetsoft.web.binding.drm.ColumnRefModel;
import inetsoft.web.binding.drm.DataRefModel;
import inetsoft.web.binding.model.*;
import inetsoft.web.binding.service.DataRefModelFactoryService;
import inetsoft.web.composer.model.condition.ConditionUtil;
import inetsoft.web.composer.model.condition.ConditionModel;
import inetsoft.web.composer.model.vs.*;
import inetsoft.web.composer.vs.objects.controller.VSObjectPropertyService;
import inetsoft.web.composer.vs.objects.controller.VSTrapService;
import inetsoft.web.service.HighlightService;
import inetsoft.web.viewsheet.service.CommandDispatcher;
import org.springframework.stereotype.Service;

import java.security.Principal;
import java.util.*;
import java.util.function.Supplier;

@Service
@ClusterProxy
public class HighlightDialogService {

   public HighlightDialogService(DataRefModelFactoryService dataRefModelFactoryService,
                                 HighlightService highlightService,
                                 VSObjectPropertyService vsObjectPropertyService,
                                 ViewsheetService viewsheetService,
                                 VSTrapService vsTrapService)
   {
      this.dataRefModelFactoryService = dataRefModelFactoryService;
      this.highlightService = highlightService;
      this.vsObjectPropertyService = vsObjectPropertyService;
      this.viewsheetService = viewsheetService;
      this.vsTrapService = vsTrapService;
   }


   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public HighlightDialogModel getHighlightDialogModel(@ClusterProxyKey String runtimeId, String objectId, Integer row, Integer col, String colName, boolean isAxis, boolean isText, Principal principal)
      throws Exception
   {
      return readHighlightDialogModel(runtimeId, objectId, row, col, colName, isAxis, isText,
                                      false, principal);
   }

   /**
    * Same read as {@link #getHighlightDialogModel}, but a chart mark highlight for a named
    * measure is read from that measure's own group even where the chart type reads one chart-wide
    * group. That is where highlights set while the chart was another type stay behind; the model
    * returned holds them, so a write-back with {@link HighlightDialogModel#setRefLevelGroup}
    * set replaces the same group it read.
    */
   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public HighlightDialogModel getRefLevelHighlightDialogModel(
      @ClusterProxyKey String runtimeId, String objectId, Integer row, Integer col,
      String colName, boolean isAxis, boolean isText, Principal principal) throws Exception
   {
      return readHighlightDialogModel(runtimeId, objectId, row, col, colName, isAxis, isText,
                                      true, principal);
   }

   private HighlightDialogModel readHighlightDialogModel(
      String runtimeId, String objectId, Integer row, Integer col, String colName,
      boolean isAxis, boolean isText, boolean refLevelGroup, Principal principal) throws Exception
   {
      RuntimeViewsheet rvs = viewsheetService.getViewsheet(runtimeId, principal);
      Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();
      Viewsheet viewsheet = rvs.getViewsheet();
      VSAssembly assembly = viewsheet.getAssembly(objectId);
      VSAssemblyInfo assemblyInfo = assembly.getVSAssemblyInfo();
      HighlightDialogModel model = new HighlightDialogModel();
      model.setVizModern(VizContext.of(assemblyInfo).modern);
      DataRefModel[] fields = null;
      String tableName = null;
      VSTableLens lens = null;
      TableDataPath dataPath = null;

      if(box.isPresent() && assemblyInfo instanceof TableDataVSAssemblyInfo) {
         lens = box.get().getVSTableLens(objectId, false);

         if(assembly instanceof CrosstabVSAssembly) {
            VSCrosstabInfo cinfo = ((CrosstabVSAssembly) assembly).getVSCrosstabInfo();
            boolean cellSupplied = row != null || col != null;
            DataRef[] aggregates = cinfo.getRuntimeAggregates();
            Object tableData = box.get().getData(objectId);
            VSTableLens vsLens = lens;
            Supplier<String[]> listedNames = memoize(
               () -> listedMeasureNames(
                  tableData, vsLens.getTableDataPath(vsLens.getHeaderRowCount(),
                                                     vsLens.getHeaderColCount()),
                  aggregates.length));
            int[] resolved = resolveStackedMeasureCell(aggregates,
               cinfo.isSummarySideBySide(), lens.getHeaderRowCount(), lens.getHeaderColCount(),
               colName, cellSupplied, listedNames);

            if(resolved != null) {
               row = resolved[0];
               col = resolved[1];
            }
            else if(colName != null && !cellSupplied) {
               throw new IllegalArgumentException(
                  "colName '" + colName + "' is not one of the measures of '" + objectId +
                  "' that resolve to a data cell (" +
                  String.join(", ", resolvableMeasureNames(aggregates, listedNames)) +
                  "); use row/col to address header, dimension or total cells.");
            }
         }
         else if(colName != null) {
            int[] resolved = resolvePlainTableCell(lens, colName, row, col, objectId);

            if(resolved != null) {
               row = resolved[0];
               col = resolved[1];
            }
         }

         row = row == null ? 0 : row;
         col = col == null ? 0 : col;
         dataPath = lens.getTableDataPath(row, col);

         if(assemblyInfo instanceof TableVSAssemblyInfo) {
            model.setTableAssembly(true);
            model.setShowRow(true);

            if(((TableVSAssemblyInfo) assemblyInfo).isForm()) {
               FormTableLens formLens = box.get().getFormTableLens(objectId);

               model.setConfirmChanges(formLens != null &&
                                          formLens.getRowCount() != lens.getRowHeights().length);
            }
         }
      }

      Worksheet ws = viewsheet.getBaseWorksheet();

      if(ws != null && assembly instanceof TableVSAssembly) {
         TableVSAssembly table = (TableVSAssembly) assembly;
         Assembly assembly0 = ws.getAssembly(table.getTableName() + "_O");

         if(assembly0 instanceof BoundTableAssembly) {
            model.setShowRow(!((BoundTableAssembly) assembly0).isCrosstab());
         }
      }

      if(assemblyInfo instanceof DataVSAssemblyInfo) {
         SourceInfo sourceInfo = ((DataVSAssemblyInfo) assemblyInfo).getSourceInfo();
         ColumnSelection cols = null;

         if(sourceInfo != null && sourceInfo.getSource() != null) {
            tableName = sourceInfo.getSource();
            model.setTableName(tableName);
         }

         if(ws != null && VSEventUtil.checkBaseWSPermission(
            viewsheet, principal, viewsheetService.getAssetRepository(), ResourceAction.READ))
         {
            List<DataRef> refs = this.highlightService.getRefsForVSAssembly(
               rvs, assembly, row == null ? 0 : row, col == null ? 0 : col,
               dataPath, colName, true);

            if(refs.size() > 0) {
               cols = new ColumnSelection();
               refs.forEach(cols::addAttribute);

               if(assemblyInfo instanceof ChartVSAssemblyInfo) {
                  ChartDescriptor desc = ((ChartVSAssemblyInfo) assemblyInfo).getChartDescriptor();
                  ChartInfo cinfo = ((ChartVSAssemblyInfo) assemblyInfo).getVSChartInfo();

                  if(isText) {
                     HighlightService.processStackMeasures(desc, cinfo, cols, colName);
                  }

                  if(colName != null && colName.startsWith(BoxDataSet.MAX_PREFIX)) {
                     HighlightService.processBoxplot(cinfo, cols);
                  }
               }

               if(box.isPresent() && assembly instanceof CalcTableVSAssembly) {
                  TableLens table = (TableLens) box.get().getData(assembly.getAbsoluteName());

                  if(table instanceof RuntimeCalcTableLens) {
                     List<String> nonSupportBrowseFields = this.highlightService.
                        getNamedGroupFields((RuntimeCalcTableLens) table, refs);
                     model.setNonsupportBrowseFields(nonSupportBrowseFields);
                  }
               }
            }

            if(cols != null) {
               fields = ConditionUtil
                  .getDataRefModelsFromColumnSelection(cols, dataRefModelFactoryService, 0);

               for(int i = 0; i < fields.length; i++) {
                  DataRefModel column = fields[i];

                  if(column instanceof ColumnRefModel) {
                     DataRefModel ref = ((ColumnRefModel) column).getDataRefModel();

                     if(ref instanceof DateRangeRefModel) {
                        String originalType = ((DateRangeRefModel) ref).getOriginalType();
                        int option = ((DateRangeRefModel) ref).getOption();

                        if(XSchema.TIME.equals(originalType) || XSchema.DATE.equals(originalType)) {
                           fields[i].setDataType(DateRangeRef.getDataType(option, originalType));
                        }
                        else {
                           fields[i].setDataType(ref.getDataType());
                        }
                     }
                  }
               }

               model.setFields(fields);
            }
         }
      }

      List<HighlightModel> highlightModelList = new ArrayList<>();

      if(assemblyInfo instanceof TableDataVSAssemblyInfo) {
         model.setRow(row == null ? 0 : row);
         model.setCol(col == null ? 0 : col);
         TableHighlightAttr tableHighlightAttr = ((TableDataVSAssemblyInfo) assemblyInfo)
            .getHighlightAttr();

         if(tableHighlightAttr != null) {
            HighlightGroup cells = tableHighlightAttr.getHighlight(dataPath);

            if(cells != null && !cells.isEmpty()) {
               for(String name : cells.getNames()) {
                  Highlight cellHighlight = cells.getHighlight(name);
                  HighlightModel highlightModel =
                     highlightService.convertHighlightToModel(cellHighlight);
                  VSConditionDialogModel vsConditionDialogModel = highlightModel
                     .getVsConditionDialogModel();
                  vsConditionDialogModel.setTableName(tableName);
                  vsConditionDialogModel.setFields(fields);
                  highlightModelList.add(highlightModel);
               }
            }

            if(assemblyInfo instanceof TableVSAssemblyInfo) {
               highlightService.getRowHighlight(tableHighlightAttr, highlightModelList, model,
                                                dataPath, tableName, fields);
            }
         }
      }
      else {
         HighlightGroup highlightGroup = null;
         boolean unboundCheck = false;

         if(assemblyInfo instanceof ChartVSAssemblyInfo) {
            model.setChartAssembly(true);
            model.setMeasure(colName);
            model.setAxis(isAxis);
            model.setText(isText);
            model.setShowFont(isText);
            VSChartInfo chartInfo = ((ChartVSAssemblyInfo) assemblyInfo).getVSChartInfo();
            HighlightRef highlightRef =
               (HighlightRef) getMeasure(chartInfo, colName, true, isAxis, isText);
            boolean wordCloud = GraphTypeUtil.isWordCloud(chartInfo);
            boolean boxplot = colName != null && colName.startsWith(BoxDataSet.MAX_PREFIX);

            if(highlightRef instanceof VSChartDimensionRef ||
               highlightRef instanceof VSChartAggregateRef &&
                  ((VSChartAggregateRef) highlightRef).isDiscrete())
            {
               model.setShowFont(true);
            }

            if(isText && highlightRef != null) {
               highlightGroup = GraphUtil.getTextHighlightGroup(highlightRef, chartInfo);
            }
            else if(readsChartLevelGroup(chartInfo, (ChartRef) highlightRef,
                                         refLevelGroup && !isAxis))
            {
               if(isText) {
                  highlightGroup = chartInfo.getTextHighlightGroup();
               }
               else {
                  highlightGroup = chartInfo.getHighlightGroup();
               }
            }
            else {
               highlightGroup = highlightRef.getHighlightGroup();
               unboundCheck = isUnboundCheckApplicable(
                  chartInfo, highlightRef, isAxis, isText, boxplot, wordCloud);
            }

            boolean refOnAxis = Arrays.stream(chartInfo.getRTAxisFields())
               .anyMatch(a -> a.equals(highlightRef));

            if(boxplot && model.getFields() != null) {
               // boxplot fields already set (with max/min/q75/q25/mid), don't override. (63113)
            }
            else if(!wordCloud && (!GraphTypes.isTreemap(chartInfo.getChartType()) &&
               !GraphTypes.isRelation(chartInfo.getChartType()) || refOnAxis))
            {
               if(highlightRef instanceof VSChartDimensionRef) {
                  DataRef hColumnRef = highlightService.getDimensionColumnRef(highlightRef);
                  highlightService.fixColumnDataType(hColumnRef);
                  List<DataRefModel> fieldList = new ArrayList<>();
                  fieldList.add(dataRefModelFactoryService.createDataRefModel(hColumnRef));

                  // if select chart axis, should only do highlight on axis columns, if select plot
                  // area, can do highlight not only the drill Members columns.
                  if(!isAxis && !GraphTypes.isRelation(chartInfo.getChartType())) {
                     // For a field with a drillMembers script which turns into multiple fields at
                     // runtime. Get all the matching field names
                     for(DataRef ref : chartInfo.getRTFields()) {
                        if(ref instanceof VSChartDimensionRef) {
                           VSChartDimensionRef dim = (VSChartDimensionRef) ref;

                           // Do not add the same dimension.
                           if(dim.equalsContent0(highlightRef, true)) {
                              continue;
                           }

                           if(listContainsCol(fieldList, ref)) {
                              continue;
                           }

                           if(!Tool.equals(((VSChartDimensionRef) highlightRef).getGroupColumnValue(),
                                           dim.getGroupColumnValue()) ||
                              !Tool.equals(((VSChartDimensionRef) highlightRef).getFullName(),
                                           dim.getFullName()))
                           {
                              fieldList.add(dataRefModelFactoryService.createDataRefModel(ref));
                           }
                        }
                        else if(ref instanceof VSChartAggregateRef) {
                           VSChartAggregateRef agg = (VSChartAggregateRef) ref;

                           // Do not add the same dimension.
                           if(agg.equals(highlightRef, true)) {
                              continue;
                           }

                           fieldList.add(dataRefModelFactoryService.createDataRefModel(ref));
                        }
                     }
                  }

                  fields = fieldList.toArray(new DataRefModel[fieldList.size()]);
                  model.setFields(fields);
               }
               else if(highlightRef instanceof VSChartAggregateRef &&
                  ((VSChartAggregateRef) highlightRef).isDiscrete())
               {
                  DataRefModel refModel =
                     dataRefModelFactoryService.createDataRefModel(highlightRef);
                  fields = new DataRefModel[]{ refModel };
                  model.setFields(fields);
               }
               else if(highlightRef instanceof VSChartAggregateRef && boxplot) {

               }
            }
         }
         else if(assemblyInfo instanceof OutputVSAssemblyInfo) {
            if(!(assemblyInfo instanceof TextVSAssemblyInfo)) {
               model.setImageObj(true);
            }

            ScalarBindingInfo bindingInfo = ((OutputVSAssemblyInfo) assemblyInfo)
               .getScalarBindingInfo();
            String dtype = bindingInfo != null ? bindingInfo
               .getColumnType() : XSchema.STRING;
            ColumnRef valueRef = new ColumnRef(new AttributeRef(null, "value"));
            valueRef.setDataType(dtype);
            fields = new DataRefModel[]{dataRefModelFactoryService.createDataRefModel(
               valueRef)};
            model.setFields(fields);
            highlightGroup = ((OutputVSAssemblyInfo) assemblyInfo).getHighlightGroup();
         }

         if(highlightGroup != null && !highlightGroup.isEmpty()) {
            String[] names = highlightGroup.getNames();
            final boolean checkUnbound = unboundCheck;

            for(String name : names) {
               Highlight highlight = highlightGroup.getHighlight(name);
               HighlightModel highlightModel = highlightService.convertHighlightToModel(highlight);
               VSConditionDialogModel vsConditionDialogModel = highlightModel
                  .getVsConditionDialogModel();
               vsConditionDialogModel.setFields(fields);
               vsConditionDialogModel.setTableName(tableName);

               if(checkUnbound) {
                  vsConditionDialogModel.setUnboundFields(
                     findUnboundFields(vsConditionDialogModel.getConditionList(), fields));
               }

               highlightModelList.add(highlightModel);
            }
         }
      }

      model.setHighlights(highlightModelList.toArray(new HighlightModel[0]));
      model.setRevision(rvs.getWriteRevision());
      return model;
   }

   /**
    * The physical {@code {row, col}} of a crosstab's stacked aggregate measure named by
    * {@code colName}, or {@code null} when there is nothing to resolve or nothing to disambiguate.
    *
    * <p>{@code lens.getTableDataPath(row, col)} is a pure function of {@code (row, col)} alone --
    * {@code colName} plays no part in it -- so two calls that differ only in which measure they
    * name, both leaving {@code row}/{@code col} at their caller-omitted default, always land on the
    * exact same {@code TableDataPath}. Every stacked measure's highlight then collapses onto the
    * one cell the first measure occupies (bug 76307), the same way {@code colName} already fails to
    * disambiguate the fields available in {@code getRefsForVSAssembly} -- it is read there too, but
    * only to filter, never to pick a cell.
    *
    * <p>A crosstab's stacked measures sit at one fixed offset apart from the first data cell -- one
    * row apart when stacked (the default), one column apart when
    * {@code VSCrosstabInfo#isSummarySideBySide()} -- in the same order as
    * {@code VSCrosstabInfo#getRuntimeAggregates()}, which is also the order
    * {@code AbstractCrosstabVSAQuery} assigns each aggregate's column when it builds the rendered
    * lens. Reusing that order resolves the measure's cell directly, without re-deriving the lens's
    * own row/col header traversal.
    *
    * <p>Mirrors the chart branch below, where {@code colName} is already a standalone address
    * (a chart has no rows/columns to combine it with) -- here it takes priority over whatever
    * {@code row}/{@code col} arrived, but only once it actually matches one of this crosstab's
    * aggregates; a {@code colName} naming something else (or absent, or a single-aggregate crosstab
    * with an explicit row/col) leaves {@code row}/{@code col}
    * untouched.
    */
   static int[] resolveStackedMeasureCell(DataRef[] runtimeAggregates, boolean summarySideBySide,
                                          int headerRowCount, int headerColCount, String colName)
   {
      return resolveStackedMeasureCell(runtimeAggregates, summarySideBySide, headerRowCount,
                                       headerColCount, colName, false);
   }

   /**
    * @param cellSupplied whether the caller supplied an explicit row/col. With 2+ aggregates a
    *                     matching {@code colName} always wins (bug 76307). With exactly one
    *                     aggregate the measure's data cell is simply the first data cell, so
    *                     {@code colName} only applies when no cell was supplied -- an explicit
    *                     cell (e.g. a subtotal or grand-total cell) is never silently moved
    *                     (bug 78776). The placeholder aggregate a crosstab carries
    *                     while none is bound is never matched.
    */
   static int[] resolveStackedMeasureCell(DataRef[] runtimeAggregates, boolean summarySideBySide,
                                          int headerRowCount, int headerColCount, String colName,
                                          boolean cellSupplied)
   {
      return resolveStackedMeasureCell(runtimeAggregates, summarySideBySide, headerRowCount,
                                       headerColCount, colName, cellSupplied, null);
   }

   /**
    * @param listedNames the names the rendered lens lists for the measures, one per runtime
    *                    aggregate and in the same order (see {@link #listedMeasureNames}), or
    *                    {@code null} when unavailable. A measure whose lens name differs from its
    *                    runtime ref's own name -- one with a calculator ("Change from previous
    *                    year of ...: Sum(X).1"), or a duplicate of an earlier measure ("Sum(X).1") --
    *                    is the name {@code list_highlights} advertises, so it is matched too, but
    *                    only after no runtime ref name matched, so a {@code colName} accepted
    *                    without it resolves exactly as before. A {@code colName} naming two
    *                    measures' lens names is refused as ambiguous rather than resolved to the
    *                    first (bug 81483).
    */
   static int[] resolveStackedMeasureCell(DataRef[] runtimeAggregates, boolean summarySideBySide,
                                          int headerRowCount, int headerColCount, String colName,
                                          boolean cellSupplied, Supplier<String[]> listedNames)
   {
      if(colName == null || runtimeAggregates == null || runtimeAggregates.length == 0 ||
         runtimeAggregates.length < 2 && cellSupplied)
      {
         return null;
      }

      int index = -1;

      for(int i = 0; i < runtimeAggregates.length; i++) {
         if(runtimeAggregates[i] instanceof VSAggregateRef &&
            !VSUtil.isFake(runtimeAggregates[i]))
         {
            VSAggregateRef aggregate = (VSAggregateRef) runtimeAggregates[i];

            if(Tool.equals(aggregate.getName(), colName) ||
               Tool.equals(aggregate.getFullName(), colName))
            {
               index = i;
               break;
            }
         }
      }

      if(index < 0 && listedNames != null) {
         String[] listed = listedNames.get();

         if(listed != null && listed.length == runtimeAggregates.length) {
            for(int i = 0; i < listed.length; i++) {
               if(runtimeAggregates[i] instanceof VSAggregateRef &&
                  !VSUtil.isFake(runtimeAggregates[i]) && Tool.equals(listed[i], colName))
               {
                  if(index >= 0) {
                     throw new IllegalArgumentException(
                        "colName '" + colName + "' names more than one measure of the crosstab; " +
                        "use row/col to address the cell.");
                  }

                  index = i;
               }
            }
         }
      }

      if(index < 0) {
         return null;
      }

      return summarySideBySide
         ? new int[] { headerRowCount, headerColCount + index }
         : new int[] { headerRowCount + index, headerColCount };
   }

   /**
    * The names the crosstab lens lists for its measures -- the names {@code list_highlights}
    * advertises -- one per measure, in measure order, read from the first data cell. {@code null}
    * when the lens does not list exactly {@code aggregateCount} measures there (an active date
    * comparison inserts columns the runtime aggregates do not map to one by one), so no name can be
    * matched with a measure by position.
    */
   static String[] listedMeasureNames(Object tableData, TableDataPath firstDataCell,
                                      int aggregateCount)
   {
      if(!(tableData instanceof TableLens)) {
         return null;
      }

      TableLens table = (TableLens) tableData;
      CrossFilter cross = Util.getCrossFilter(table);

      if(cross == null || cross.getDataIndexes() == null ||
         cross.getDataIndexes().length != aggregateCount)
      {
         return null;
      }

      Field[] fields = TableHighlightAttr.getAvailableFields(table, firstDataCell);

      // the measures are listed last, after the row and column headers of the cell
      if(fields == null || fields.length < aggregateCount) {
         return null;
      }

      String[] names = new String[aggregateCount];

      for(int i = 0; i < aggregateCount; i++) {
         names[i] = fields[fields.length - aggregateCount + i].getName();
      }

      return names;
   }

   /**
    * The measure names a crosstab {@code colName} resolves to a data cell, for an error message.
    * When the lens lists one name per runtime aggregate these are the names
    * {@code list_highlights} advertises; a runtime aggregate's own full name is then not offered,
    * as it wraps the already-aggregated column again ("Sum(Sum(X))"). Without that listing the
    * full name is the only spelling that addresses a calculator copy, so it stays.
    */
   static List<String> resolvableMeasureNames(DataRef[] runtimeAggregates,
                                              Supplier<String[]> listedNames)
   {
      Set<String> names = new LinkedHashSet<>();
      String[] listed = listedNames == null ? null : listedNames.get();
      boolean useListed = listed != null && runtimeAggregates != null &&
         listed.length == runtimeAggregates.length;

      for(int i = 0; runtimeAggregates != null && i < runtimeAggregates.length; i++) {
         if(runtimeAggregates[i] instanceof VSAggregateRef &&
            !VSUtil.isFake(runtimeAggregates[i]))
         {
            names.add("'" + (useListed ? listed[i]
               : ((VSAggregateRef) runtimeAggregates[i]).getFullName()) + "'");
         }
      }

      return new ArrayList<>(names);
   }

   private static <T> Supplier<T> memoize(Supplier<T> supplier) {
      Object[] holder = new Object[1];
      boolean[] done = new boolean[1];

      return () -> {
         if(!done[0]) {
            holder[0] = supplier.get();
            done[0] = true;
         }

         @SuppressWarnings("unchecked")
         T value = (T) holder[0];
         return value;
      };
   }

   /**
    * Resolves {@code colName} on a non-crosstab table to its first data cell. When the caller
    * supplied no cell and {@code colName} names no rendered column (hidden, unbound, or
    * misspelled), refuses rather than defaulting to header cell (0, 0) -- bug 78848. A caller
    * that supplied {@code row}/{@code col} keeps them ({@code null} is returned).
    */
   static int[] resolvePlainTableCell(TableLens lens, String colName, Integer row, Integer col,
                                      String objectId)
   {
      int[] resolved = resolveNamedColumnCell(lens, colName);

      if(resolved == null && row == null && col == null) {
         throw new IllegalArgumentException(
            "colName '" + colName + "' is not a rendered column of '" + objectId +
            "'; use row/col to address a cell.");
      }

      return resolved;
   }

   /**
    * Resolves {@code colName} to a genuine DATA cell -- {@code {row, col}} -- on a non-crosstab
    * table-type assembly (plain table or calc table); the equivalent of
    * {@link #resolveStackedMeasureCell} for the case that method's {@code instanceof
    * CrosstabVSAssembly} guard excludes.
    *
    * <p>Without this, {@code colName} was never consulted outside the crosstab branch: {@code row}/
    * {@code col} stayed whatever the caller passed (defaulting to 0/0), and
    * {@code lens.getTableDataPath(row, col)} landed on column 0's HEADER cell -- a highlight that
    * then never matches any rendered DATA row (bug 76558 / VSH-001).
    *
    * <p>{@code colName} naming no column on this lens (or absent) returns {@code null}, leaving
    * {@code row}/{@code col} untouched, same as {@code resolveStackedMeasureCell}'s fallback.
    */
   static int[] resolveNamedColumnCell(TableLens lens, String colName) {
      if(colName == null) {
         return null;
      }

      int col = Util.findColumn(lens, colName);

      if(col < 0) {
         return null;
      }

      return new int[] { lens.getHeaderRowCount(), col };
   }

   /**
    * The first genuine DATA cell of a table-type assembly -- {@code {row, col}}.
    *
    * <p>A caller with no region in mind cannot assume {@code (1, 1)}: a crosstab with 2+
    * aggregates inserts one extra header row (side by side) or column (stacked, the default)
    * labeling each aggregate, which shifts the real first data cell past {@code (1, 1)} on
    * whichever axis carries it. {@code VSTableLens} already tracks this per assembly, so this
    * reads it directly rather than guessing a literal.
    *
    * <p>Non-table assemblies (e.g. a chart) don't address highlights by row/col at all, so
    * {@code {1, 1}} is returned unused as a harmless default.
    */
   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public int[] getFirstDataCell(@ClusterProxyKey String runtimeId, String objectId,
                                 Principal principal) throws Exception
   {
      RuntimeViewsheet rvs = viewsheetService.getViewsheet(runtimeId, principal);
      Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();
      Viewsheet viewsheet = rvs.getViewsheet();
      VSAssembly assembly = viewsheet.getAssembly(objectId);
      VSAssemblyInfo assemblyInfo = assembly.getVSAssemblyInfo();

      if(box.isPresent() && assemblyInfo instanceof TableDataVSAssemblyInfo) {
         VSTableLens lens = box.get().getVSTableLens(objectId, false);
         return new int[] { lens.getHeaderRowCount(), lens.getHeaderColCount() };
      }

      return new int[] { 1, 1 };
   }

   /**
    * The fields {@link #getHighlightDialogModel} lists for the crosstab cell {@code row}/{@code col}
    * only because of the active date comparison. Pass the model's own (resolved) row/col so the
    * data path is the one its fields were listed for.
    */
   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public HighlightService.DateComparisonFields getDateComparisonFields(
      @ClusterProxyKey String runtimeId, String objectId, Integer row, Integer col,
      Principal principal) throws Exception
   {
      RuntimeViewsheet rvs = viewsheetService.getViewsheet(runtimeId, principal);
      Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();
      VSAssembly assembly = rvs.getViewsheet().getAssembly(objectId);

      if(box.isEmpty() || !(assembly instanceof CrosstabVSAssembly) || row == null || col == null) {
         return HighlightService.DateComparisonFields.NONE;
      }

      VSTableLens lens = box.get().getVSTableLens(objectId, false);
      TableDataPath dataPath = lens == null ? null : lens.getTableDataPath(row, col);
      return highlightService.getDateComparisonFields(rvs, assembly, dataPath);
   }

   /**
    * Check if the field list of the highlight dialog is the authoritative list of the bound
    * fields, so that a condition on a field outside of it can be reported as unbound. This is
    * only true for the highlight of a measure in the plot area of a bar/line/area chart whose
    * highlights are stored on the measure itself. Everything else uses a narrower or reshaped
    * field list (axis, text, boxplot, discrete measure, shared group of a merged chart, map,
    * treemap, relation, sunburst, icicle, gantt, radar, word cloud, multi-style/aesthetic
    * charts), where a valid condition may be absent from the list. (81634)
    */
   static boolean isUnboundCheckApplicable(ChartInfo chartInfo, HighlightRef highlightRef,
                                           boolean isAxis, boolean isText, boolean boxplot,
                                           boolean wordCloud)
   {
      if(isAxis || isText || boxplot || wordCloud || chartInfo == null ||
         !(highlightRef instanceof VSChartAggregateRef) ||
         ((VSChartAggregateRef) highlightRef).isDiscrete() ||
         chartInfo instanceof MergedVSChartInfo || chartInfo.isMultiStyles() ||
         chartInfo.isMultiAesthetic())
      {
         return false;
      }

      int type = chartInfo.getRTChartType();

      return GraphTypes.isBar(type) || GraphTypes.isLine(type) || GraphTypes.isArea(type);
   }

   /**
    * Find the condition fields that are not in the field list. The match is the same as the one
    * used by the condition field combo box on the client: same view, or same attribute, entity
    * and type.
    *
    * @return the views of the unbound fields, or null if the list can't be used for the check.
    */
   static String[] findUnboundFields(Object[] conditionList, DataRefModel[] fields) {
      if(conditionList == null || fields == null || fields.length == 0) {
         return null;
      }

      Set<String> unbound = new LinkedHashSet<>();

      for(Object item : conditionList) {
         if(!(item instanceof ConditionModel) || ((ConditionModel) item).getField() == null) {
            continue;
         }

         DataRefModel field = ((ConditionModel) item).getField();

         if(field.getView() != null && !isInFields(field, fields)) {
            unbound.add(field.getView());
         }
      }

      return unbound.toArray(new String[0]);
   }

   private static boolean isInFields(DataRefModel field, DataRefModel[] fields) {
      for(DataRefModel ref : fields) {
         if(Tool.equals(ref.getView(), field.getView())) {
            return true;
         }
      }

      for(DataRefModel ref : fields) {
         if(Tool.equals(ref.getAttribute(), field.getAttribute()) &&
            Tool.equals(ref.getEntity(), field.getEntity()) &&
            ref.getClass() == field.getClass())
         {
            return true;
         }
      }

      return false;
   }

   private boolean listContainsCol(List<DataRefModel> list, DataRef ref) {
      for(int i = 0; i < list.size(); i++) {
         DataRefModel refModel = list.get(i);

         if(refModel instanceof BDimensionRefModel && ref instanceof VSChartDimensionRef) {
            VSChartDimensionRef dim = (VSChartDimensionRef) ref;
            BDimensionRefModel bdim = (BDimensionRefModel) refModel;

            if(Tool.equals(bdim.getName(), dim.getName()) &&
               Tool.equals(bdim.getFullName(), dim.getFullName()))
            {
               return true;
            }
         }
         else if(refModel instanceof BAggregateRefModel && ref instanceof VSChartAggregateRef) {
            VSChartAggregateRef agg = (VSChartAggregateRef) ref;
            BAggregateRefModel bagg = (BAggregateRefModel) refModel;

            if(Tool.equals(bagg.getName(), agg.getName()) &&
               Tool.equals(bagg.getFullName(), agg.getFullName()))
            {
               return true;
            }
         }
      }

      return false;
   }

   @ClusterWriteMethod
   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public Void setHighlightDialogModel(@ClusterProxyKey String runtimeId, String objectId,
                                       HighlightDialogModel model, String linkUri, Principal principal,
                                       CommandDispatcher dispatcher) throws Exception
   {
      RuntimeViewsheet rvs = viewsheetService.getViewsheet(runtimeId, principal);
      Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();

      if(box.isEmpty()) {
         return null;
      }

      Viewsheet viewsheet = rvs.getViewsheet();
      VSAssembly assembly = viewsheet.getAssembly(objectId);
      VSAssemblyInfo oldAssemblyInfo = assembly.getVSAssemblyInfo();
      VSAssemblyInfo assemblyInfo = updateHighlights(model, oldAssemblyInfo, box.get(), principal);

      this.vsObjectPropertyService.editObjectProperty(
         rvs, assemblyInfo, objectId, objectId, linkUri, principal, dispatcher,
         true, model.getRevision());

      return null;
   }

   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public VSTableTrapModel checkVSTableTrap(@ClusterProxyKey String runtimeId, HighlightDialogModel model,
                                            String objectId, Principal principal) throws Exception
   {
      RuntimeViewsheet rvs = viewsheetService.getViewsheet(runtimeId, principal);
      Viewsheet vs = rvs.getViewsheet();
      VSAssembly assembly = vs.getAssembly(objectId);
      Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();

      if(box.isEmpty() || !(assembly instanceof TableVSAssembly)) {
         return VSTableTrapModel.builder()
            .showTrap(false)
            .build();
      }

      TableVSAssemblyInfo oinfo = (TableVSAssemblyInfo) assembly.getInfo().clone();
      VSAssemblyInfo ninfo = updateHighlights(model, oinfo, box.get(), principal);
      assembly.setVSAssemblyInfo(ninfo);

      VSTableTrapModel result = vsTrapService.checkTrap(rvs, oinfo, ninfo);
      assembly.setVSAssemblyInfo(oinfo);

      return result;
   }

   private VSAssemblyInfo updateHighlights(HighlightDialogModel model,
                                           VSAssemblyInfo oldAssemblyInfo,
                                           ViewsheetSandbox box, Principal principal)
      throws Exception
   {
      VSAssemblyInfo assemblyInfo = (VSAssemblyInfo) Tool.clone(oldAssemblyInfo);
      HighlightModel[] highlights = model.getHighlights();

      if(assemblyInfo instanceof TableDataVSAssemblyInfo) {
         VSTableLens lens = box.getVSTableLens(oldAssemblyInfo.getAbsoluteName(), false);
         TableDataPath dataPath = lens.getTableDataPath(model.getRow(), model.getCol());
         TableHighlightAttr tableHighlightAttr = ((TableDataVSAssemblyInfo) assemblyInfo)
            .getHighlightAttr();

         if(tableHighlightAttr == null) {
            tableHighlightAttr = new TableHighlightAttr();
            ((TableDataVSAssemblyInfo) assemblyInfo).setHighlightAttr(tableHighlightAttr);
         }

         HighlightGroup cells = tableHighlightAttr.getHighlight(dataPath);
         cells = cells == null ? new HighlightGroup() : cells;
         cells.removeHighlights(HighlightGroup.DEFAULT_LEVEL);

         for(HighlightModel highlightModel : highlights) {
            if(!highlightModel.isApplyRow()) {
               cells.addHighlight(highlightModel.getName(),
                                  highlightService.convertModelToHighlight(highlightModel, principal));
            }
         }

         tableHighlightAttr.setHighlight(dataPath, cells);

         if(assemblyInfo instanceof TableVSAssemblyInfo) {
            highlightService.applyToRowHighlight(tableHighlightAttr,
                                                 dataPath, highlights, principal);
         }
      }
      else if(assemblyInfo instanceof ChartVSAssemblyInfo) {
         VSChartInfo chartInfo = ((ChartVSAssemblyInfo) assemblyInfo).getVSChartInfo();
         applyChartHighlights(chartInfo, model,
                              hm -> highlightService.convertModelToHighlight(hm, principal));
      }
      else if(assemblyInfo instanceof OutputVSAssemblyInfo) {
         HighlightGroup highlightGroup = ((OutputVSAssemblyInfo) assemblyInfo)
            .getHighlightGroup();
         highlightGroup = highlightGroup == null ? new HighlightGroup() : highlightGroup;
         highlightGroup.removeHighlights(HighlightGroup.DEFAULT_LEVEL);

         for(HighlightModel highlightModel : highlights) {
            highlightGroup.addHighlight(highlightModel.getName(),
                                        highlightService.convertModelToHighlight(highlightModel, principal));
         }

         ((OutputVSAssemblyInfo) assemblyInfo).setHighlightGroup(highlightGroup);
      }

      return assemblyInfo;
   }

   /**
    * True when {@code ref}, resolved from {@code name}, is a chart measure the active date
    * comparison derives: a runtime aggregate carrying a calculator with no design-time field of
    * that name behind it. Runtime-only period dimensions are not derived measures.
    */
   public static boolean isDerivedDateComparisonRef(VSChartInfo chartInfo, String name,
                                                    DataRef ref)
   {
      return name != null && chartInfo.getFieldByName(name, false) == null &&
         ref instanceof VSChartAggregateRef && ((VSChartAggregateRef) ref).getCalculator() != null;
   }

   /**
    * True when a chart highlight for {@code ref} lives in the chart-wide group rather than in the
    * ref's own group. That is the case for no ref at all, and for a measure (or any ref of a geo
    * chart) on a merged chart that is not a single-measure radar or a gantt.
    *
    * @param refLevelGroup true to address a resolved {@code ref}'s own group regardless; ignored
    *                      when {@code ref} is null, as there is no group of its own to address.
    */
   public static boolean readsChartLevelGroup(ChartInfo chartInfo, ChartRef ref,
                                              boolean refLevelGroup)
   {
      if(ref == null) {
         return true;
      }

      return !refLevelGroup && chartInfo instanceof MergedVSChartInfo &&
         !GraphTypes.isRadarOne(chartInfo) && !GraphTypes.isGantt(chartInfo.getChartType()) &&
         (ref.isMeasure() || GraphTypes.isGeo(chartInfo.getChartType()));
   }

   /**
    * Writes the dialog's highlights onto the chart. While a date comparison is active the measure
    * resolves to a runtime clone, which is dropped whenever the runtime refs are replaced
    * (clear / option switch), so the design-time ref is written too (set and delete both flow
    * through here with the full kept list).
    */
   static void applyChartHighlights(VSChartInfo chartInfo, HighlightDialogModel model,
                                    HighlightConverter convert) throws Exception
   {
      HighlightModel[] highlights = model.getHighlights();
      HighlightGroup highlightGroup = null;
      HighlightRef highlightRef =
         (HighlightRef) getMeasure(chartInfo, model.getMeasure(), false,
                                   model.isAxis(), model.isText(), true);
      // the design-time ref the runtime date-comparison clone was cloned from; a write that
      // only reaches the clone is dropped when the runtime refs are replaced (clear/switch)
      HighlightRef persistedRef = highlightRef == null ? null :
         (HighlightRef) getMeasure(chartInfo, model.getMeasure(), false,
                                   model.isAxis(), model.isText(), false);
      // true to use highlight in chartInfo.
      boolean infoHL = readsChartLevelGroup(chartInfo, (ChartRef) highlightRef,
                                            model.isRefLevelGroup() && !model.isAxis());

      // A measure the date comparison derives (e.g. "Change from previous year of ...: Sum(X)")
      // is a runtime aggregate carrying a calculator with no design-time field behind it, so a
      // highlight set on it does not survive the comparison changing.
      // getMeasure() can fall back to the runtime fields, so only a design-only lookup says
      // whether a design field exists.
      boolean derived = isDerivedDateComparisonRef(chartInfo, model.getMeasure(), highlightRef);

      if(model.isRejectDerivedMeasure() && derived) {
         throw new IllegalArgumentException(
            "'" + model.getMeasure() + "' is a measure derived by the active date comparison " +
            "and has no design-time field behind it, so a highlight set on it would be " +
            "lost as soon as the comparison changes or is cleared. Set the highlight on the " +
            "base measure instead.");
      }

      if(model.isText() && highlightRef != null) {
         highlightGroup = GraphUtil.getTextHighlightGroup(highlightRef, chartInfo);
      }
      else if(infoHL) {
         highlightGroup = model.isText() ? chartInfo.getTextHighlightGroup()
            : chartInfo.getHighlightGroup();
      }
      else {
         highlightGroup = highlightRef.getHighlightGroup();
      }

      highlightGroup = highlightGroup == null ? new HighlightGroup() : highlightGroup;
      highlightGroup.removeHighlights(HighlightGroup.DEFAULT_LEVEL);

      for(HighlightModel highlightModel : highlights) {
         highlightGroup.addHighlight(highlightModel.getName(),
                                     convert.convert(highlightModel));
      }

      if(model.isText() && highlightRef != null) {
         GraphUtil.setTextHighlightGroup(highlightRef, chartInfo, highlightGroup);
      }
      else if(infoHL) {
         if(model.isText()) {
            chartInfo.setTextHighlightGroup(highlightGroup);
         }
         else {
            chartInfo.setHighlightGroup(highlightGroup);
         }
      }
      else {
         highlightRef.setHighlightGroup(highlightGroup);
      }

      if(!infoHL && persistedRef != null && persistedRef != highlightRef) {
         HighlightGroup persistedGroup = model.isText() ?
            GraphUtil.getTextHighlightGroup(persistedRef, chartInfo) :
            persistedRef.getHighlightGroup();
         persistedGroup = persistedGroup == null ? new HighlightGroup() : persistedGroup;
         persistedGroup.removeHighlights(HighlightGroup.DEFAULT_LEVEL);

         for(HighlightModel highlightModel : highlights) {
            persistedGroup.addHighlight(
               highlightModel.getName(),
               convert.convert(highlightModel));
         }

         if(model.isText()) {
            GraphUtil.setTextHighlightGroup(persistedRef, chartInfo, persistedGroup);
         }
         else {
            persistedRef.setHighlightGroup(persistedGroup);
         }
      }

      chartInfo.clearRuntime();
   }

   @FunctionalInterface
   interface HighlightConverter {
      Highlight convert(HighlightModel model) throws Exception;
   }

   /**
    * The chart field a highlight write for this region lands on, resolved exactly as
    * {@link #applyChartHighlights} resolves it. {@code null} means the write goes to the
    * whole-chart highlight group (or, for {@code isText}, the chart-level text group).
    */
   public static ChartRef resolveChartHighlightRef(VSChartInfo chartInfo, String colName,
                                                   boolean isAxis, boolean isText)
   {
      return getMeasure(chartInfo, colName, false, isAxis, isText, true);
   }

   private static ChartRef getMeasure(ChartInfo chartInfo, String colName, boolean getPeriodRef,
                                      boolean isAxis, boolean isText)
   {
      return getMeasure(chartInfo, colName, getPeriodRef, isAxis, isText, true);
   }

   private static ChartRef getMeasure(ChartInfo chartInfo, String colName, boolean getPeriodRef,
                                      boolean isAxis, boolean isText, boolean useRuntimeRefs)
   {
      if(colName == null || GraphTypeUtil.isScatterMatrix(chartInfo)) {
         return null;
      }

      if(colName.startsWith(SumDataSet.ALL_HEADER_PREFIX)) {
         colName = colName.substring(SumDataSet.ALL_HEADER_PREFIX.length());
      }

      colName = BoxDataSet.getBaseName(colName);
      ChartRef ref = null;

      if(useRuntimeRefs && chartInfo instanceof VSChartInfo) {
         ChartRef[] refs = ((VSChartInfo) chartInfo).getRuntimeDateComparisonRefs();
         final String column = colName;

         ref = Arrays.stream(refs)
            .filter(chartRef -> chartRef.getFullName().equals(column))
            .findAny()
            .orElse(null);
      }


      final String finalColName = colName;

      if(ref == null) {
         // make sure it's axis and not a node. (56974)
         if(isAxis) {
            List<VSDataRef> fields = new ArrayList<>(Arrays.asList(chartInfo.getXFields()));
            fields.addAll(Arrays.asList(chartInfo.getYFields()));

            ref = (ChartRef) fields.stream()
               .filter(f -> f.getFullName().equals(finalColName))
               .findFirst().orElse(null);
         }
         else {
            ref = chartInfo.getFieldByName(colName, false);
         }
      }

      boolean textResolved = false;

      // relation highlights defined on source/target instead of textfield, which is
      // shared by source and target.
      if(ref != null && (GraphTypeUtil.isWordCloud(chartInfo) || isText)) {
         AestheticRef aref = null;
         boolean noTextBinding = chartInfo instanceof RelationChartInfo &&
            Tool.equals(ref, ((RelationChartInfo) chartInfo).getSourceField());

         if(!noTextBinding) {
            aref = chartInfo.isMultiAesthetic() && ref instanceof ChartBindable
               ? ((ChartBindable) ref).getTextField() : chartInfo.getTextField();
         }

         if(aref != null && (aref.getFullName().equals(colName) || isText)) {
            ref = (ChartRef) aref.getDataRef();
            // a text highlight belongs to the bound text field, don't override it below. (81499, 81501)
            textResolved = isText;
         }
      }

      if(GraphTypes.isTreemap(chartInfo.getRTChartType()) && !isAxis && !textResolved) {
         ChartRef[] groups = chartInfo.getGroupFields();

         if(groups != null) {
            ref = Arrays.stream(groups)
               .filter(f -> f.getFullName().equals(finalColName))
               .findFirst().orElse(null);
         }
      }

      if(ref == null && GraphTypes.isRelation(chartInfo.getRTChartType()) && !isAxis) {
         ChartRef field = ((RelationChartInfo) chartInfo).getTargetField();

         if(isSameRef(field, colName)) {
            ref = field;
         }

         field = ((RelationChartInfo) chartInfo).getSourceField();

         if(ref == null && isSameRef(field, colName)) {
            ref = field;
         }
      }

      if(ref == null && GraphTypes.isGantt(chartInfo.getChartType()) && !isAxis) {
         ChartRef field = ((GanttChartInfo) chartInfo).getStartField();

         if(isSameRef(field, colName)) {
            ref = field;
         }

         field = ((GanttChartInfo) chartInfo).getEndField();

         if(ref == null && isSameRef(field, colName)) {
            ref = field;
         }

         field = ((GanttChartInfo) chartInfo).getMilestoneField();

         if(ref == null && isSameRef(field, colName)) {
            ref = field;
         }
      }

      if(ref == null) {
         // make sure it's axis and not a node. (56974)
         if(isAxis) {
            List<VSDataRef> fields = new ArrayList<>(Arrays.asList(chartInfo.getXFields()));
            fields.addAll(Arrays.asList(chartInfo.getYFields()));
            ref = (ChartRef) fields.stream()
               .filter(f -> f.getFullName().equals(finalColName))
               .findFirst().orElse(null);
         }
         else {
            ref = chartInfo.getFieldByName(colName, false);
         }
      }

      if(chartInfo instanceof VSChartInfo && ref == null) {
         boolean periodPartRef = ((VSChartInfo) chartInfo).isPeriodPartRef(colName);
         ChartRef periodRef = ((VSChartInfo) chartInfo).getPeriodField();

         if(periodPartRef) {
            // for period part ref load the runtime field and set for design field.
            if(getPeriodRef) {
               ref = chartInfo.getFieldByName(colName, true);
            }
            else if(periodRef != null) {
               ChartRef periodField = (ChartRef) periodRef.clone();

               if(periodField instanceof VSDimensionRef) {
                  ((VSDimensionRef) periodField).setDates(null);
               }

               ref = chartInfo.getFieldByName(periodField.getFullName(), false);
            }
         }

         if(ref == null && ((VSChartInfo) chartInfo).isPeriodRef(colName)) {
            ref = periodRef;
         }
      }

      if(ref == null) {
         // get the runtime field first and then find the design time ref based
         // on this runtime field
         ref = chartInfo.getFieldByName(colName, true);

         if(ref instanceof VSChartDimensionRef) {
            VSChartDimensionRef rtDim = (VSChartDimensionRef) ref;
            VSDataRef[] fields = chartInfo.getFields();

            if(GraphTypes.isRadarOne(chartInfo)) {
               ChartRef groupField = chartInfo.getGroupField(0);

               // ensure priority is given to matching group fields rather than aesthetic fields.
               if(groupField instanceof VSChartDimensionRef) {
                  VSDataRef[] arr = new VSDataRef[fields.length + 1];
                  arr[0] = groupField;
                  System.arraycopy(fields, 0, arr, 1, fields.length);
                  fields = arr;
               }
            }

            for(VSDataRef vsDataRef : fields) {
               if(vsDataRef instanceof VSChartDimensionRef) {
                  VSChartDimensionRef dim = (VSChartDimensionRef) vsDataRef;

                  if(Tool.equals(dim.getGroupColumnValue(), rtDim.getGroupColumnValue())) {
                     // in case of dynamic field, multiple dimensions (e.g. state, city) may be
                     // generated from the design time ref, we set the base ref back to
                     // the runtime ref. (61582)
                     dim.setDataRef(rtDim.getDataRef());
                     ref = (ChartRef) vsDataRef;
                     break;
                  }
               }
            }
         }
      }

      return ref;
   }

   private static boolean isSameRef(ChartRef ref, String colName) {
      return ref != null && Tool.equals(ref.getFullName(), colName);
   }

   private final DataRefModelFactoryService dataRefModelFactoryService;
   private final HighlightService highlightService;
   private final VSObjectPropertyService vsObjectPropertyService;
   private final ViewsheetService viewsheetService;
   private final VSTrapService vsTrapService;
}
