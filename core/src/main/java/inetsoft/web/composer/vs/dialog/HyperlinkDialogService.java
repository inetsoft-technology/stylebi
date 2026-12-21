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
import inetsoft.cluster.*;
import inetsoft.graph.data.BoxDataSet;
import inetsoft.graph.data.SumDataSet;
import inetsoft.graph.internal.GTool;
import inetsoft.report.Hyperlink;
import inetsoft.report.TableDataPath;
import inetsoft.report.composition.*;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.composition.graph.GraphTypeUtil;
import inetsoft.report.composition.graph.GraphUtil;
import inetsoft.report.internal.table.TableHyperlinkAttr;
import inetsoft.sree.security.IdentityID;
import inetsoft.sree.security.ResourceAction;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.AssetUtil;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.util.MessageException;
import inetsoft.util.Tool;
import inetsoft.web.binding.drm.DataRefModel;
import inetsoft.web.binding.handler.VSAssemblyInfoHandler;
import inetsoft.web.binding.service.DataRefModelFactoryService;
import inetsoft.web.composer.model.vs.*;
import inetsoft.web.composer.vs.objects.controller.VSObjectPropertyService;
import inetsoft.web.composer.vs.objects.controller.VSTrapService;
import inetsoft.web.service.HighlightService;
import inetsoft.web.viewsheet.service.*;
import org.apache.commons.lang3.ArrayUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.security.Principal;
import java.util.*;
import java.util.stream.Collectors;

@Service
@ClusterProxy
public class HyperlinkDialogService {

   public HyperlinkDialogService(CoreLifecycleService coreLifecycleService,
                                 VSObjectPropertyService vsObjectPropertyService,
                                 ViewsheetService viewsheetService,
                                 DataRefModelFactoryService dataRefModelService,
                                 VSTrapService trapService,
                                 VSAssemblyInfoHandler assemblyInfoHandler,
                                 HighlightService highlightService,
                                 AssetRepository assetRepository)
   {
      this.coreLifecycleService = coreLifecycleService;
      this.vsObjectPropertyService = vsObjectPropertyService;
      this.viewsheetService = viewsheetService;
      this.dataRefModelService = dataRefModelService;
      this.trapService = trapService;
      this.assemblyInfoHandler = assemblyInfoHandler;
      this.highlightService = highlightService;
      this.assetRepository = assetRepository;
   }

   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public HyperlinkDialogModel getHyperlinkDialogModel(@ClusterProxyKey String runtimeId, String objectId,
                                                       Integer row, Integer col, String colName, boolean isAxis,
                                                       boolean isText, boolean titleLink, boolean emptyPlotLink,
                                                       Principal principal) throws Exception
   {
      RuntimeViewsheet rvs = viewsheetService.getViewsheet(runtimeId, principal);
      Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();
      Viewsheet viewsheet = rvs.getViewsheet();
      VSAssembly assembly = viewsheet.getAssembly(objectId);
      HyperlinkDialogModel model = new HyperlinkDialogModel();
      Hyperlink hyperlink = null;

      if(box.isPresent() && assembly instanceof TableDataVSAssembly) {
         TableDataVSAssemblyInfo info = (TableDataVSAssemblyInfo) assembly.getInfo();

         VSTableLens lens = box.get().getVSTableLens(objectId, false);
         boolean isRowHeader = row < lens.getHeaderRowCount();
         TableDataPath dataPath = lens.getTableDataPath(row, col);

         if(!isRowHeader && info.getRowHyperlink() != null) {
            hyperlink = info.getRowHyperlink();
         }

         if(hyperlink == null && info.getHyperlinkAttr() != null) {
            hyperlink = info.getHyperlinkAttr().getHyperlink(dataPath);
         }

         model.setFields(getFields(rvs, assembly, row, col, dataPath, null));
         model.setRow(row);
         model.setCol(col);
         model.setTable(true);
         model.setShowRow(assembly instanceof TableVSAssembly &&
                             !(assembly instanceof EmbeddedTableVSAssembly) && !isRowHeader);
         model.setGrayedOutFields(assemblyInfoHandler.getGrayedOutFields(rvs, false));
      }
      else if(assembly instanceof ChartVSAssembly) {
         ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) assembly.getVSAssemblyInfo();
         VSChartInfo chartInfo = info.getVSChartInfo();

         if(!titleLink && !emptyPlotLink) {
            colName = resolveChartColName(info, chartInfo, colName, isAxis, isText, false);
         }

         ChartRef ref = getMeasure(chartInfo, colName, true, isAxis, isText);

         if(chartInfo instanceof MergedVSChartInfo &&
            !(GraphUtil.isDimension(ref) && !(ref instanceof VSChartGeoRef)))
         {
            hyperlink = chartInfo.getHyperlink();
         }
         else {
            ChartRef chartRef;

            if(GraphTypes.isTreemap(chartInfo.getRTChartType()) && !isAxis) {
               ChartRef[] groups = chartInfo.getGroupFields();

               if(groups != null) {
                  final String finalColName = colName;
                  chartRef = Arrays.stream(groups)
                     .filter(f -> f.getFullName().equals(finalColName))
                     .findFirst().orElse(null);
               }
               else {
                  chartRef = ref;
               }
            }
            else {
               ChartRef[] chartRefs = chartInfo.getFields(colName,
                                                          DateComparisonUtil.appliedDateComparison(info));
               chartRef = chartRefs.length == 0 ? ref : chartRefs[0];
            }

            hyperlink = chartRef instanceof HyperlinkRef ?
               ((HyperlinkRef) chartRef).getHyperlink() : null;
         }

         model.setColName(colName);

         // Fields are not applicable for title and empty plot hyperlinks since they are not
         // data-bound areas.
         if(!titleLink && !emptyPlotLink) {
            model.setFields(getFields(rvs, assembly, row, col, null, colName));
         }

         model.setTable(false);
      }
      else {
         VSAssemblyInfo info = (VSAssemblyInfo) assembly.getInfo();
         hyperlink = info.getHyperlinkValue();
         model.setFields(getFields(rvs, assembly, row, col, null, null));
         model.setTable(false);
      }

      model.setAxis(isAxis);

      if(titleLink) {
         model.setTitleLink(true);
         ChartVSAssemblyInfo chartInfo = (ChartVSAssemblyInfo) assembly.getVSAssemblyInfo();
         hyperlink = chartInfo.getTitleLinkValue();
      }
      else if(emptyPlotLink) {
         model.setEmptyPlotLink(true);
         ChartVSAssemblyInfo chartInfo = (ChartVSAssemblyInfo) assembly.getVSAssemblyInfo();
         hyperlink = chartInfo.getEmptyPlotLinkValue();
      }

      if(hyperlink == null) {
         model.setLinkType(NONE);
         model.setSelf(true);
         model.setSendViewsheetParameters(true);
         model.setRevision(rvs.getWriteRevision());

         return model;
      }

      model.setBookmark(hyperlink.getBookmarkName());
      model.setTargetFrame("SELF".equals(hyperlink.getTargetFrame()) ?
                              "" : hyperlink.getTargetFrame());
      model.setSelf("SELF".equals(hyperlink.getTargetFrame()));
      model.setTooltip(hyperlink.getToolTip());
      model.setLinkType(hyperlink.getLinkType());

      int type = hyperlink.getLinkType();

      if(type == Hyperlink.WEB_LINK || type == Hyperlink.MESSAGE_LINK) {
         model.setWebLink(hyperlink.getLinkValue());
      }
      else {
         AssetEntry entry = AssetEntry.createAssetEntry(hyperlink.getLink());

         if(entry != null) {
            String path = entry.getScope() == AssetRepository.USER_SCOPE &&
               principal.getName().equals(entry.getUser().convertToKey()) ?
               Tool.MY_DASHBOARD + "/" + entry.getPath() : entry.getPath();
            model.setAssetLinkId(hyperlink.getLink());
            model.setAssetLinkPath(path);
         }
         else {
            model.setAssetLinkId(hyperlink.getLink());
            model.setAssetLinkPath(hyperlink.getLink());
         }
      }

      model.setDisableParameterPrompt(hyperlink.isDisablePrompting());
      model.setSendSelectionsAsParameters(hyperlink.isSendSelectionParameters());
      model.setSendViewsheetParameters(hyperlink.isSendReportParameters());
      model.setApplyToRow(hyperlink.isApplyToRow());

      List<InputParameterDialogModel> parameters = new ArrayList<>();

      for(String name : hyperlink.getParameterNames()) {
         InputParameterDialogModel paramModel = new InputParameterDialogModel();
         paramModel.setName(name);
         paramModel.setValue(fixParameterValue(hyperlink.getParameterType(name),
                                               hyperlink.getParameterField(name)));
         paramModel.setType(hyperlink.getParameterType(name));
         paramModel.setValueSource(paramModel.getType() == null ? "field": "constant");
         parameters.add(paramModel);
      }

      model.setParamList(parameters);
      model.setRevision(rvs.getWriteRevision());

      return model;
   }

   @ClusterWriteMethod
   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public Void setHyperlinkDialogModel(@ClusterProxyKey String runtimeId, String objectId, HyperlinkDialogModel model,
                                       @LinkUri String linkUri, Principal principal, CommandDispatcher dispatcher) throws Exception
   {
      RuntimeViewsheet rvs = viewsheetService.getViewsheet(runtimeId, principal);
      Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();
      Viewsheet viewsheet = rvs.getViewsheet();
      VSAssembly assembly = viewsheet.getAssembly(objectId);
      Hyperlink hyperlink = getHyperlink(model, principal);

      if(assembly instanceof TableDataVSAssembly) {
         TableDataVSAssemblyInfo info = (TableDataVSAssemblyInfo) assembly.getInfo();

         if(box.isPresent() && !model.isApplyToRow()) {
            VSTableLens lens = box.get().getVSTableLens(objectId, false);
            TableDataPath dataPath = lens.getTableDataPath(model.getRow(), model.getCol());

            if(model.isRejectDerivedMeasure() && model.getLinkType() != NONE &&
               assembly instanceof CrosstabVSAssembly)
            {
               requireNoDateComparisonOnlyHeader(
                  dataPath, highlightService.getDateComparisonFields(rvs, assembly, dataPath));
            }

            if(info.getHyperlinkAttr() == null) {
               info.setHyperlinkAttr(new TableHyperlinkAttr());
            }

            info.getHyperlinkAttr().setHyperlink(dataPath, hyperlink);
            info.setRowHyperlink(null);
         }
         else {
            info.setHyperlinkAttr(new TableHyperlinkAttr());
            info.setRowHyperlink(hyperlink);
         }

         int hint = assembly.setVSAssemblyInfo(info);

         this.coreLifecycleService.execute(rvs, assembly.getAbsoluteName(), linkUri, hint,
                                           dispatcher);
      }
      else if(assembly instanceof ChartVSAssembly) {
         ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) Tool.clone(assembly.getVSAssemblyInfo());
         VSChartInfo chartInfo = info.getVSChartInfo();

         // Before every lookup below: they all match the name exactly, and a name that matches
         // no field lands the link nowhere while the call still reports success.
         if(!model.isTitleLink() && !model.isEmptyPlotLink()) {
            model.setColName(resolveChartColName(info, chartInfo, model.getColName(),
                                                 model.isAxis(), model.isText(),
                                                 model.isRejectDerivedMeasure()));
         }

         ChartRef ref = getMeasure(chartInfo, model.getColName(), true, model.isAxis(), model.isText());
         DataRef dcRef = info.getDCBIndingRef(model.getColName());
         ChartRef[] chartRefs = chartInfo.getFields(model.getColName(), dcRef != null);

         // A measure the date comparison derives has no design-time field behind it, so a link
         // set on it is dropped as soon as the comparison changes or is cleared.
         if(model.isRejectDerivedMeasure() && !model.isTitleLink() && !model.isEmptyPlotLink() &&
            HighlightDialogService.isDerivedDateComparisonRef(
               chartInfo, model.getColName(), dcRef))
         {
            throw new IllegalArgumentException(
               "'" + model.getColName() + "' is a measure derived by the active date comparison " +
               "and has no design-time field behind it, so a link set on it would be lost as " +
               "soon as the comparison changes or is cleared. Set the link on the base measure " +
               "instead.");
         }

         // A field only the date comparison adds (a re-leveled or inserted period dimension, a
         // temp group) lives on runtime clones alone: the design-time lookup below finds nothing
         // to write the link to, so it would be accepted and then lost. Clearing a link is let
         // through since it cannot lose anything.
         if(model.isRejectDerivedMeasure() && !model.isTitleLink() && !model.isEmptyPlotLink() &&
            model.getLinkType() != NONE && dcRef != null &&
            chartInfo.getFieldByName(model.getColName(), false) == null)
         {
            throw new IllegalArgumentException(
               "'" + model.getColName() + "' exists only while the active date comparison is " +
               "on and has no design-time field behind it, so a link set on it would be lost " +
               "as soon as the comparison changes or is cleared. Set the link on the base " +
               "field instead (e.g. the original date dimension), or clear the date comparison " +
               "first.");
         }

         if(model.isTitleLink()) {
            info.setTitleLinkValue(hyperlink);
         }

         if(model.isEmptyPlotLink()) {
            info.setEmptyPlotLinkValue(hyperlink);
         }

         if(!model.isTitleLink() && !model.isEmptyPlotLink()) {
            if(GraphTypes.isTreemap(chartInfo.getRTChartType()) && !model.isAxis()) {
               ChartRef[] groups = chartInfo.getGroupFields();

               if(groups != null) {
                  final String finalColName = model.getColName();
                  chartRefs = new ChartRef[]{ Arrays.stream(groups)
                                                 .filter(f -> f.getFullName().equals(finalColName))
                                                 .findFirst().orElse(null) };
               }
            }

            // An axis link on a measure whose axis is linear has no label to carry it, so it
            // would only land on the data points. Programmatic path only: the Composer GUI never sets the
            // flag and keeps accepting it.
            if(model.isRejectDerivedMeasure() && model.isAxis() &&
               model.getLinkType() != NONE && dcRef == null &&
               isLinearMeasureAxisLink(chartInfo, chartRefs))
            {
               throw new IllegalArgumentException(
                  "'" + model.getColName() + "' is a measure on a linear axis, so the axis " +
                  "labels of that axis carry no link and a link set with axis:true would only " +
                  "apply to the data points. Drop axis:true to set the data-point link on " +
                  "purpose, or name a dimension to link its axis labels.");
            }

            // A treemap-family chart has no axis, so an axis link on one of its fields lands on
            // the color/shape/size/text ref that carries the same column: a second destination
            // the plain address never reads and the data-point lookup may shadow. Programmatic path only:
            // the Composer GUI cannot offer an axis link there. Clearing is let through so a link
            // stored by an earlier build can still be removed.
            if(model.isRejectDerivedMeasure() && model.isAxis() &&
               model.getLinkType() != NONE && GraphTypes.isTreemap(chartInfo.getRTChartType()))
            {
               throw new IllegalArgumentException(
                  "'" + model.getColName() + "' is on a chart type that has no axis, so " +
                  "axis:true has no axis label to carry a link here. Drop axis:true to set the " +
                  "link on the field's data points.");
            }

            if(chartInfo instanceof MergedVSChartInfo &&
               !(GraphUtil.isDimension(ref) && !(ref instanceof VSChartGeoRef)))
            {
               ((MergedVSChartInfo) chartInfo).setHyperlink(hyperlink);
            }
            else {
               if(dcRef instanceof ChartRef) {
                  chartRefs = (ChartRef[]) ArrayUtils.add(chartRefs, dcRef);
               }

               if(chartRefs.length == 0 && ref != null) {
                  if(ref instanceof HyperlinkRef) {
                     ((HyperlinkRef) ref).setHyperlink(hyperlink);
                  }
               }
               else {
                  for(ChartRef chartRef : chartRefs) {
                     if(chartRef instanceof HyperlinkRef) {
                        ((HyperlinkRef) chartRef).setHyperlink(hyperlink);
                     }
                  }

                  // While a date comparison is active the refs above are runtime clones that
                  // are dropped when the runtime refs are rebuilt (clear / option switch), so
                  // the design-time ref is written too. Set and clear both flow through here.
                  if(dcRef != null) {
                     ChartRef design = chartInfo.getFieldByName(model.getColName(), false);

                     if(design instanceof HyperlinkRef) {
                        ((HyperlinkRef) design).setHyperlink(hyperlink);
                     }
                  }
               }
            }
         }

         this.vsObjectPropertyService.editObjectProperty(
            rvs, info, objectId, objectId, linkUri, principal, dispatcher, true, model.getRevision());
      }
      else {
         VSAssemblyInfo info = (VSAssemblyInfo) assembly.getInfo();

         info.setHyperlinkValue(hyperlink);
         int hint = assembly.setVSAssemblyInfo(info);

         this.coreLifecycleService.execute(rvs, assembly.getAbsoluteName(), linkUri, hint,
                                           dispatcher);
      }

      return null;
   }

   /**
    * Whether an axis link written to {@code refs} is provably dead: every ref is a true measure
    * (a non-discrete aggregate) whose axis the engine draws on a {@code LinearScale}, which has
    * no label area to carry a link (see {@code GraphGenerator.createMeasureScale}). Anything not
    * provable returns false, so the write goes ahead as before: no refs, any dimension, a
    * chart type whose scales this does not model (merged, polar, on the chart or on any
    * measure), a separated graph's per-measure scales (except by the aggregate/numeric rule),
    * and a date-typed or unknown-typed unaggregated measure (TimeScale / CategoricalScale).
    */
   static boolean isLinearMeasureAxisLink(VSChartInfo chartInfo, ChartRef[] refs) {
      if(chartInfo == null || refs == null || refs.length == 0 ||
         chartInfo instanceof MergedVSChartInfo)
      {
         return false;
      }

      // rtype is a stored field that can be stale, so both are tested
      if(isMergedOrPolar(chartInfo.getChartType()) ||
         isMergedOrPolar(chartInfo.getRTChartType()))
      {
         return false;
      }

      List<ChartRef> shelves = new ArrayList<>();
      shelves.addAll(Arrays.asList(chartInfo.getXFields()));
      shelves.addAll(Arrays.asList(chartInfo.getYFields()));

      for(ChartRef shelfRef : shelves) {
         if(shelfRef instanceof VSChartAggregateRef a &&
            (isMergedOrPolar(a.getChartType()) || isMergedOrPolar(a.getRTChartType())))
         {
            return false;
         }
      }

      for(ChartRef ref : refs) {
         if(!(ref instanceof ChartAggregateRef) || ((ChartAggregateRef) ref).isDiscrete() ||
            !isLinearScaleMeasure(chartInfo, (ChartAggregateRef) ref))
         {
            return false;
         }
      }

      return true;
   }

   private static boolean isMergedOrPolar(int type) {
      return GraphTypes.isMergedGraphType(type) || GraphTypes.isPolar(type);
   }

   private static boolean isLinearScaleMeasure(VSChartInfo chartInfo, ChartAggregateRef ref) {
      boolean separated = chartInfo.isSeparatedGraph();

      // log axis: only where the shared descriptor is the one the engine reads
      if(!separated) {
         AxisDescriptor desc = ref.isSecondaryY() ? chartInfo.getRTAxisDescriptor2() == null
            ? chartInfo.getAxisDescriptor2() : chartInfo.getRTAxisDescriptor2()
            : chartInfo.getRTAxisDescriptor() == null
            ? chartInfo.getAxisDescriptor() : chartInfo.getRTAxisDescriptor();

         if(desc != null && desc.isLogarithmicScale()) {
            return true;
         }

         // several measures in a non-separated graph share one scale
         ChartRef[] shelf = Arrays.asList(chartInfo.getXFields()).contains(ref)
            ? chartInfo.getXFields() : chartInfo.getYFields();

         if(Arrays.stream(shelf).filter(r -> r instanceof ChartAggregateRef a && !a.isDiscrete())
            .count() > 1)
         {
            return true;
         }
      }

      // single measure scale: createMeasureScale
      String type = ref.getDataType();

      if(XSchema.isDateType(type)) {
         return false;
      }

      return ref.isAggregateEnabled() || AssetUtil.isNumberType(type);
   }

   /**
    * A crosstab header the active date comparison adds (a re-leveled or inserted period
    * dimension) has no design-time field behind it: its cell path is keyed by that runtime name,
    * and the key is re-matched by position on the next binding apply, so the link is lost or
    * lands on another header. The product's own dialog accepts it and loses it the same way; the
    * external-service path refuses it up front. Only header cells are guarded, since only their loss is shown.
    */
   static void requireNoDateComparisonOnlyHeader(
      TableDataPath dataPath, HighlightService.DateComparisonFields fields)
   {
      String[] path = dataPath == null ? null : dataPath.getPath();

      if(path == null || path.length == 0 || dataPath.getType() != TableDataPath.GROUP_HEADER) {
         return;
      }

      String header = path[path.length - 1];

      if(fields.isDerived(header) || fields.isAmbiguous(header)) {
         throw new IllegalArgumentException(
            "'" + header + "' exists only while the active date comparison is on and has no " +
            "design-time field behind it, so a link set on this header would be lost or moved " +
            "to another header as soon as the comparison changes or is cleared. Set the link " +
            "on a header of the base field instead, or clear the date comparison first.");
      }
   }

   /**
    * Throws when a chart region's {@code colName} matches no field the write path would store a
    * link on (the same test and message set_hyperlink refuses with), so a read of such a name is
    * refused instead of reporting "no link". A name that differs from a bound field only by case
    * passes, as the read path resolves it. The text flag is not part of a read, so it is false.
    */
   public static void requireChartColName(ChartVSAssemblyInfo info, String colName,
                                          boolean isAxis)
   {
      resolveChartColName(info, info.getVSChartInfo(), colName, isAxis, false, true);
   }

   /**
    * Resolves a chart region's colName to the name the write path actually matches. A name the
    * lookups find is returned as is. Otherwise the one bound field that differs from it only by
    * case is returned. With {@code refuse}, a name that still lands nowhere (no match, or
    * several fields differing only by case) throws, naming it and the bound fields; without it
    * the name is returned unchanged.
    */
   private static String resolveChartColName(ChartVSAssemblyInfo info, VSChartInfo chartInfo,
                                             String colName, boolean isAxis, boolean isText,
                                             boolean refuse)
   {
      if(colName == null || colName.isBlank() ||
         landsOnField(info, chartInfo, colName, isAxis, isText))
      {
         return colName;
      }

      Set<String> bound = new LinkedHashSet<>();
      Set<String> names = new LinkedHashSet<>();
      List<ChartRef> refs = new ArrayList<>(Arrays.asList(chartInfo.getRuntimeDateComparisonRefs()));
      refs.addAll(Arrays.asList(chartInfo.getBindingRefs(false)));
      refs.addAll(Arrays.asList(chartInfo.getBindingRefs(true)));

      for(VSDataRef field : chartInfo.getFields()) {
         if(field instanceof ChartRef) {
            refs.add((ChartRef) field);
         }
      }

      for(ChartRef field : refs) {
         if(field != null) {
            bound.add(field.getFullName());
            names.add(field.getFullName());
            names.add(field.getName());
         }
      }

      List<String> matches = names.stream().filter(colName::equalsIgnoreCase)
         .collect(Collectors.toList());

      if(matches.size() == 1 && landsOnField(info, chartInfo, matches.get(0), isAxis, isText)) {
         return matches.get(0);
      }

      if(!refuse) {
         return colName;
      }

      if(matches.size() == 1 && GraphTypes.isTreemap(chartInfo.getRTChartType()) && !isAxis) {
         // bound, but on a size/color channel; a treemap attaches links to group fields only
         String linkable = bound.stream()
            .filter(n -> landsOnField(info, chartInfo, n, isAxis, isText))
            .collect(Collectors.joining(", "));
         throw new IllegalArgumentException(
            "'colName' '" + colName + "' is bound on a size/color channel of this chart, which " +
            "carries no link for this chart type, so a link set on it would be stored nowhere. " +
            "Only group fields can take a link here: " + linkable + ".");
      }

      throw new IllegalArgumentException(
         matches.size() > 1 ?
            "'colName' '" + colName + "' matches several fields that differ only by case (" +
            String.join(", ", matches) + "). Pass the exact name." :
            "'colName' '" + colName + "' is not a field bound on this chart, so a link set on it " +
            "would be stored nowhere. The chart's fields are: " + String.join(", ", bound) + ".");
   }

   /**
    * Whether the data-point address (plain) and the axis-label address ({@code axis:true}) of
    * {@code colName} resolve to the same {@code ChartRef}, i.e. share its one Hyperlink slot.
    * They resolve to different refs on a treemap-family chart, whose group field is a different
    * ref from the color/size field carrying the same column. Null when either address resolves
    * to nothing, so the caller keeps its own answer.
    */
   public static Boolean sharesLinkSlot(ChartVSAssemblyInfo info, String colName, boolean isText) {
      VSChartInfo chartInfo = info == null ? null : info.getVSChartInfo();

      if(chartInfo == null || colName == null) {
         return null;
      }

      ChartRef plain = getMeasure(chartInfo, colName, true, false, isText);
      ChartRef axis = getMeasure(chartInfo, colName, true, true, isText);
      return plain == null || axis == null ? null : plain == axis;
   }

   /** Whether a write for {@code colName} finds a field to store the link on. */
   private static boolean landsOnField(ChartVSAssemblyInfo info, VSChartInfo chartInfo,
                                       String colName, boolean isAxis, boolean isText)
   {
      return getMeasure(chartInfo, colName, true, isAxis, isText) != null ||
         info.getDCBIndingRef(colName) != null ||
         chartInfo.getFields(colName, false).length > 0;
   }

   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public VSTableTrapModel checkVSTableTrap(@ClusterProxyKey String runtimeId, HyperlinkDialogModel model,
                                            String objectId, Principal principal) throws Exception
   {
      RuntimeViewsheet rvs = viewsheetService.getViewsheet(runtimeId, principal);
      Viewsheet vs = rvs.getViewsheet();
      VSAssembly assembly = (VSAssembly) vs.getAssembly(objectId);
      Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();

      if(box.isEmpty() || !(assembly instanceof TableVSAssembly)) {
         return VSTableTrapModel.builder()
            .showTrap(false)
            .build();
      }

      TableVSAssemblyInfo oinfo = (TableVSAssemblyInfo) assembly.getInfo().clone();
      TableVSAssemblyInfo ninfo = (TableVSAssemblyInfo) assembly.getInfo().clone();
      Hyperlink hyperlink = getHyperlink(model, principal);
      VSTableLens lens = box.get().getVSTableLens(objectId, false);
      TableDataPath dataPath = lens.getTableDataPath(model.getRow(), model.getCol());

      if(ninfo.getHyperlinkAttr() == null) {
         ninfo.setHyperlinkAttr(new TableHyperlinkAttr());
      }

      ninfo.getHyperlinkAttr().setHyperlink(dataPath, hyperlink);
      assembly.setVSAssemblyInfo(ninfo);

      VSTableTrapModel result = trapService.checkTrap(rvs, oinfo, ninfo);
      assembly.setVSAssemblyInfo(oinfo);

      return result;
   }

   public Hyperlink getHyperlink(HyperlinkDialogModel model, Principal principal) {
      Hyperlink hyperlink;

      if(model.getLinkType() == NONE) {
         hyperlink = null;
      }
      else {
         hyperlink = new Hyperlink();

         hyperlink.setLinkType(model.getLinkType());
         hyperlink.setLink((model.getLinkType() == Hyperlink.WEB_LINK ||
            model.getLinkType() == Hyperlink.MESSAGE_LINK) ?
                              model.getWebLink() : model.getAssetLinkId());

         if(model.getLinkType() == Hyperlink.VIEWSHEET_LINK) {
            String bm = model.getBookmark();
            AssetEntry entry = bm == null ? null : getReadableLinkEntry(model.getAssetLinkId(), principal);

            if(entry != null) {
               IdentityID currentUser = IdentityID.getIdentityIDFromKey(principal.getName());
               VSBookmarkInfo[] bookmarks = VSUtil.getBookmarks(entry, currentUser);
               int userIdx = bm.lastIndexOf('(') > 0 ? bm.lastIndexOf('(') : bm.length();
               String bookmarkName = bm.substring(0, userIdx);

               for(VSBookmarkInfo bookmark : bookmarks) {
                  if(bookmark.getName().equals(bookmarkName)) {
                     hyperlink.setBookmarkName(bookmark.getName());
                     hyperlink.setBookmarkUser(bookmark.getOwner().convertToKey());
                     break;
                  }
               }
            }
         }

         hyperlink.setTargetFrame(model.getTargetFrame());
         hyperlink.setToolTip(model.getTooltip());
         hyperlink.setDisablePrompting(model.isDisableParameterPrompt());
         hyperlink.setSendReportParameters(model.isSendViewsheetParameters());
         hyperlink.setSendSelectionParameters(model.isSendSelectionsAsParameters());
         hyperlink.setApplyToRow(model.isApplyToRow());
         hyperlink.removeAllParameterFields();

         for(InputParameterDialogModel param : model.getParamList()) {
            if("constant".equals(param.getValueSource())) {
               hyperlink.setParameterType(param.getName(), param.getType());
            }

            hyperlink.setParameterField(param.getName(), GTool.toString(param.getValue()));
         }
      }

      return hyperlink;
   }

   /**
    * Get the entry of a hyperlink target viewsheet if the principal may read it.
    *
    * @return the entry, or <tt>null</tt> if the id is malformed or the viewsheet is not readable.
    */
   private AssetEntry getReadableLinkEntry(String id, Principal principal) {
      AssetEntry entry = id == null ? null : AssetEntry.createAssetEntry(id);

      if(entry == null || principal == null) {
         return null;
      }

      // the id is client supplied and its orgID is kept, so check READ as opening
      // the viewsheet does (including the cross-org and the other user's private viewsheet
      // checks) and resolve no bookmark for a viewsheet the caller cannot open
      try {
         assetRepository.checkAssetPermission(principal, entry, ResourceAction.READ, true);
      }
      catch(MessageException ex) {
         return null;
      }
      catch(Exception ex) {
         LOG.warn("Failed to check viewsheet permission: {}", id, ex);
         return null;
      }

      return entry;
   }

   private String fixParameterValue(String type, String value) {
      if(value == null) {
         return value;
      }

      int idx = value.indexOf("'");

      if(idx < 0) {
         return value;
      }

      int idx0 = value.lastIndexOf("'");

      if(XSchema.DATE.equals(type) || XSchema.TIME.equals(type) ||
         XSchema.TIME_INSTANT.equals(type)) {
         return value.substring(idx + 1, idx0);
      }

      return value;
   }

   private List<DataRefModel> getFields(RuntimeViewsheet rvs, VSAssembly assembly,
                                        int row, int col, TableDataPath dpath,
                                        String colName) throws Exception
   {
      if(assembly instanceof OutputVSAssembly &&
         ((OutputVSAssembly) assembly).getScalarBindingInfo() != null) {
         DataRef column = ((OutputVSAssembly) assembly).getScalarBindingInfo().getColumn();

         if(column != null) {
            if(column instanceof ColumnRef) {
               column = VSUtil.getVSColumnRef((ColumnRef) column);
            }

            DataRefModel ref = this.dataRefModelService.createDataRefModel(column);

            if(ref.getEntity() != null && ref.getName().startsWith(ref.getEntity() + ".")) {
               ref.setName(ref.getName().substring(ref.getEntity().length() + 1));
            }

            return Collections.singletonList(ref);
         }
      }

      List<DataRef> refs = this.highlightService.getRefsForVSAssembly(
         rvs, assembly, row, col, dpath, colName, false, true);

      if(assembly instanceof ChartVSAssembly) {
         ChartVSAssemblyInfo assemblyInfo = (ChartVSAssemblyInfo) assembly.getInfo();
         ChartInfo cinfo = assemblyInfo.getVSChartInfo();

         if(colName != null && colName.startsWith(BoxDataSet.MAX_PREFIX)) {
            processBoxplot(cinfo, refs);
         }
      }

      List<DataRefModel> models =  this.getAvailableRefs(assembly, refs, colName)
         .stream()
         .distinct()
         .map(this.dataRefModelService::createDataRefModel)
         .collect(Collectors.toList());

      for(int i = 0; i < models.size(); i ++) {
         if(models.get(i).getAttribute().isEmpty()) {
            models.get(i).setName("Column [" + i + "]");
         }
      }

      return models;
   }

   private static void processBoxplot(ChartInfo info, List<DataRef> refs) {
      if(GraphTypes.isBoxplot(info.getRTChartType())) {
         for(int i = refs.size() - 1; i >= 0; i--) {
            ChartRef ref = info.getFieldByName(refs.get(i).getName(), false);

            if(!(ref instanceof VSChartDimensionRef)) {
               refs.remove(i);
            }
         }

         List<XAggregateRef> yrefs = GraphUtil.getMeasures(info.getYFields());

         if(yrefs.isEmpty()) {
            yrefs = GraphUtil.getMeasures(info.getXFields());
         }

         for(XAggregateRef yref : yrefs) {
            String name = yref.getName();
            refs.add(new ColumnRef(new AttributeRef(name)));
            refs.add(new ColumnRef(new AttributeRef(BoxDataSet.MAX_PREFIX + name)));
            refs.add(new ColumnRef(new AttributeRef(BoxDataSet.MEDIUM_PREFIX + name)));
            refs.add(new ColumnRef(new AttributeRef(BoxDataSet.MIN_PREFIX + name)));
            refs.add(new ColumnRef(new AttributeRef(BoxDataSet.Q25_PREFIX + name)));
            refs.add(new ColumnRef(new AttributeRef(BoxDataSet.Q75_PREFIX + name)));
         }
      }
   }

   /**
    * Get avaliable data refs for hyperlink parameter, for a measure data ref,
    * all refs is avaliable, for a dimension ref, only the dimension refs binding
    * in the same axis, and should be outer of the specifield field is avaliable.
    */
   private List<DataRef> getAvailableRefs(VSAssembly assembly, List<DataRef> refs,
                                          String fieldName)
   {
      if(!(assembly instanceof ChartVSAssembly)) {
         return refs;
      }

      VSChartInfo vschartInfo = ((ChartVSAssembly) assembly).getVSChartInfo();
      return getAvailableRefs(vschartInfo, refs, fieldName);
   }

   /**
    * Get field for hyperlink parameters.
    */
   public static List<DataRef> getAvailableRefs(ChartInfo chartInfo, List<DataRef> refs,
                                                String fieldName)
   {
      ChartRef href = chartInfo.getFieldByName(fieldName, true);

      // aggregate and geo ref support all binding
      if(!isAbsoluteDim(href)) {
         return refs;
      }

      ChartRef[] xrefs = chartInfo.getRTXFields();
      ChartRef[] brefs = null;

      for(int i = 0; i < xrefs.length; i++) {
         if(xrefs[i] != null && Tool.equals(fieldName, xrefs[i].getFullName())) {
            brefs = xrefs;
            break;
         }
      }

      if(brefs == null) {
         ChartRef[] yrefs = getChartFields(chartInfo, fieldName);

         for(int i = 0; i < yrefs.length; i++) {
            if(yrefs[i] != null && Tool.equals(fieldName, yrefs[i].getFullName())) {
               brefs = yrefs;
               break;
            }
         }
      }

      if(GraphTypeUtil.isBreakByRadar(chartInfo))  {
         ChartRef[] grefs = chartInfo.getRTGroupFields();
         List<ChartRef> list = new ArrayList<>();

         for(int i = 0; i < grefs.length; i++) {
            if(GraphUtil.isDimension(grefs[i])) {
               list.add(grefs[i]);
            }

            if(Tool.equals(GraphUtil.getBaseName(grefs[i]), fieldName)) {
               break;
            }
         }

         brefs = list.toArray(new ChartRef[list.size()]);
      }

      boolean ganttField = false;

      if(brefs == null && chartInfo instanceof GanttChartInfo) {
         ChartRef field = ((GanttChartInfo) chartInfo).getRTStartField();

         if(field == null) {
            field = ((GanttChartInfo) chartInfo).getRTEndField();
         }

         if(field == null) {
            field = ((GanttChartInfo) chartInfo).getRTMilestoneField();
         }

         if(field != null && Tool.equals(fieldName, field.getFullName())) {
            brefs = new ChartRef[1];
            brefs[0] = field;
            ganttField = true;
         }
      }

      if(brefs == null || brefs.length <= 0) {
         return refs;
      }

      List<DataRef> nrefs = new ArrayList<>();

      for(int i = 0; i < brefs.length; i++) {
         if(GraphUtil.isDimension(brefs[i]) || ganttField) {
            boolean found = false;

            for(int j = 0; j < refs.size(); j++) {
               if(brefs[i] != null && refs.get(j) != null &&
                  Tool.equals(brefs[i].getFullName(), refs.get(j).getName()))
               {
                  nrefs.add(refs.get(j));
                  found = true;
                  break;
               }
            }

            if(!found) {
               for(int j = 0; j < refs.size(); j++) {
                  if(brefs[i] != null && refs.get(j) != null &&
                     Tool.equals(brefs[i].getName(), refs.get(j).getName()))
                  {
                     nrefs.add(refs.get(j));
                     break;
                  }
               }
            }

            if(Tool.equals(brefs[i].getFullName(), fieldName)) {
               break;
            }
         }
      }

      return nrefs;
   }


   private static ChartRef[] getChartFields(ChartInfo info, String fieldName) {
      ChartRef[] chartRefs = info.getRTYFields();

      if(info instanceof VSChartInfo) {
         VSChartInfo vschartInfo = (VSChartInfo) info;

         if(vschartInfo.isPeriodRef(fieldName)) {
            chartRefs = (ChartRef[]) ArrayUtils.add(chartRefs, vschartInfo.getPeriodField());
         }
      }

      return chartRefs;
   }

   /**
    * Check the ref is dimension ref but not geo ref.
    */
   private static boolean isAbsoluteDim(ChartRef ref) {
      return GraphUtil.isDimension(ref) && !(ref instanceof GeoRef);
   }

   // get the measure associated with this hyperlink dialog
   private static ChartRef getMeasure(ChartInfo chartInfo, String colName, boolean getPeriodRef,
                                      boolean isAxis, boolean isText)
   {
      if(colName == null) {
         return null;
      }

      if(colName.startsWith(SumDataSet.ALL_HEADER_PREFIX)) {
         colName = colName.substring(SumDataSet.ALL_HEADER_PREFIX.length());
      }

      colName = BoxDataSet.getBaseName(colName);

      ChartRef ref = null;

      if(chartInfo instanceof VSChartInfo) {
         ChartRef[] refs = ((VSChartInfo) chartInfo).getRuntimeDateComparisonRefs();

         final String column = colName;
         ref = Arrays.stream(refs)
            .filter(chartRef -> chartRef.getFullName().equals(column))
            .findAny()
            .orElse(null);
      }

      if(ref == null) {
         // make sure it's axis and not a node. (56974)
         if(isAxis) {
            List<VSDataRef> fields = new ArrayList<>(Arrays.asList(chartInfo.getXFields()));
            fields.addAll(Arrays.asList(chartInfo.getYFields()));

            String finalColName = colName;
            ref = (ChartRef) fields.stream()
               .filter(f -> f.getFullName().equals(finalColName))
               .findFirst().orElse(null);
         }
         else {
            ref = chartInfo.getFieldByName(colName, false);
         }
      }

      if(GraphTypes.isTreemap(chartInfo.getRTChartType()) && !isAxis) {
         ChartRef[] groups = chartInfo.getGroupFields();

         if(groups != null) {
            final String finalColName = colName;
            ref = Arrays.stream(groups)
               .filter(f -> f.getFullName().equals(finalColName))
               .findFirst().orElse(null);
         }
      }

      // relation highlights defined on source/target instead of textfield, which is
      // shared by source and target.
      if(GraphTypeUtil.isWordCloud(chartInfo) || isText) {
         AestheticRef aref = null;
         boolean noTextBinding = chartInfo instanceof RelationChartInfo &&
            ref.equals(((RelationChartInfo) chartInfo).getSourceField());

         if(!noTextBinding) {
            aref = chartInfo.isMultiAesthetic() && ref instanceof ChartBindable
               ? ((ChartBindable) ref).getTextField() : chartInfo.getTextField();
         }

         if(aref != null && (aref.getFullName().equals(colName) || isText)) {
            ref = (ChartRef) aref.getDataRef();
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

   private final CoreLifecycleService coreLifecycleService;
   private final VSObjectPropertyService vsObjectPropertyService;
   private final ViewsheetService viewsheetService;
   private final VSTrapService trapService;
   /**
    * The dialog's "no link selected" sentinel. <b>Not a {@link Hyperlink} constant</b> — it is the
    * value {@code getHyperlinkDialogModel} reports when an assembly has no hyperlink, and the value
    * {@code getHyperlink} tests to decide to clear one. Public because any caller driving this
    * service without the Angular dialog has to speak it: sending anything else (0, say) makes
    * {@code getHyperlink} build a real {@code Hyperlink} carrying that bogus type instead of
    * clearing, so the link survives and only looks cleared.
    */
   public static final int NONE = 9;
   private final VSAssemblyInfoHandler assemblyInfoHandler;
   private final HighlightService highlightService;
   private final AssetRepository assetRepository;
   private static final Logger LOG = LoggerFactory.getLogger(HyperlinkDialogService.class);
   private final DataRefModelFactoryService dataRefModelService;
}
