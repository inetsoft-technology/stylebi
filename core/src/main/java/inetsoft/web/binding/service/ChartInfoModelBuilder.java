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
package inetsoft.web.binding.service;

import inetsoft.report.composition.graph.*;
import inetsoft.uql.ColumnSelection;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.VSChartDirectionColors;
import inetsoft.uql.viewsheet.internal.VSChartPaletteDefaults;
import inetsoft.uql.viewsheet.internal.VSUtil;
import inetsoft.uql.viewsheet.internal.VizContext;
import inetsoft.util.Tool;
import inetsoft.web.binding.drm.DataRefModel;
import inetsoft.web.binding.model.*;
import inetsoft.web.binding.model.graph.*;
import inetsoft.web.binding.model.graph.aesthetic.*;
import inetsoft.web.binding.service.graph.ChartAestheticService;
import inetsoft.web.binding.service.graph.ChartRefModelFactoryService;
import inetsoft.web.binding.service.graph.aesthetic.VisualFrameModelFactoryService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.Color;
import java.util.*;
import java.util.stream.Collectors;

public abstract class ChartInfoModelBuilder {
   public ChartInfoModelBuilder(ChartRefModelFactoryService refService,
                                ChartAestheticService aesService,
                                DataRefModelFactoryService dataRefService,
                                VisualFrameModelFactoryService visualService)
   {
      this.refService = refService;
      this.aesService = aesService;
      this.dataRefService = dataRefService;
      this.visualService = visualService;
   }

   /**
    * The context a frame seeded while rebuilding a chart from its binding model is born on. Abstract
    * on purpose: a subclass that cannot name its context must say LEGACY out loud, not inherit it.
    */
   protected abstract VizContext getVizContext();

   public ChartBindingModel createChartBinding(ChartInfo cinfo, PlotDescriptor plot, boolean wizard)
   {
      ChartBindingModel model = new ChartBindingModel();
      model.setType("chart");
      ChartRef[] refs = cinfo.getXFields();
      ChartRef[] rtRefs = cinfo.getRTXFields();

      for(int i = 0; i < refs.length; i++) {
         //Fixed bug #25182 that viewer binding should apply rt fields.
         ChartRef chartRef = refs[i];
         final String refFullName = chartRef != null ? chartRef.getFullName() : null;

         if(refs[i].isDrillVisible() && !(wizard && VSUtil.isPreparedCalcField(refs[i]))) {
            if(refs[i] instanceof VSChartAggregateRef && rtRefs != null) {
               Optional<ChartRef> rtRef = Arrays.stream(rtRefs)
                  .filter(ref -> Tool.equals(ref.getFullName(), refFullName))
                  .findFirst();

               if(rtRef.isPresent()) {
                  chartRef = rtRef.get();
               }
            }

            model.addXField(createRefModel(chartRef, cinfo,
               new OriginalDescriptor(OriginalDescriptor.X_AXIS, i)));
         }
      }

      refs = cinfo.getYFields();
      rtRefs = cinfo.getRTYFields();

      for(int i = 0; i < refs.length; i++) {
         ChartRef chartRef = refs[i];
         final String refFullName = chartRef != null ? chartRef.getFullName() : null;

         if(refs[i].isDrillVisible() && !(wizard && VSUtil.isPreparedCalcField(refs[i]))) {
            if(cinfo instanceof VSChartInfo &&
               ((VSChartInfo) cinfo).getRuntimeDateComparisonRefs() != null &&
               ((VSChartInfo) cinfo).getRuntimeDateComparisonRefs().length > 0 &&
               refs[i] instanceof VSChartAggregateRef && rtRefs != null)
            {
               Optional<ChartRef> rtRef = Arrays.stream(rtRefs)
                  .filter(ref -> Tool.equals(ref.getFullName(), refFullName))
                  .findFirst();

               if(rtRef.isPresent()) {
                  chartRef = rtRef.get();
               }
            }

            model.addYField(createRefModel(chartRef, cinfo,
               new OriginalDescriptor(OriginalDescriptor.Y_AXIS, i)));
         }
      }

      refs = cinfo.getGroupFields();

      for(int i = 0; i < refs.length; i++) {
         model.addGroupField(createRefModel(refs[i], cinfo,
            new OriginalDescriptor(OriginalDescriptor.GROUP, i)));
      }

      if(cinfo.isMultiAesthetic()) {
         List<ChartAggregateRef> aggrs = AllChartAggregateRef.getXYAggregateRefs(cinfo, false);
         HashMap<String, Integer> typeMap = aesService.getAggregateRtType(cinfo);

         if(typeMap != null && !typeMap.isEmpty() && aggrs != null) {
            aggrs = (List<ChartAggregateRef>) Tool.clone(aggrs);
            aggrs.stream()
               .filter(agg -> agg != null)
               .filter(agg -> typeMap.containsKey(agg.getFullName(false)))
               .forEach(agg -> agg.setRTChartType(typeMap.get(agg.getFullName(false))));
         }

         AllChartAggregateRef ref = new AllChartAggregateRef(cinfo, aggrs);
         model.setAllChartAggregate((AllChartAggregateRefModel)
            createRefModel(ref, cinfo,
               new OriginalDescriptor(OriginalDescriptor.ALL)));
      }

      loadVisualFrames(model, cinfo, cinfo);
      model.setMultiStyles(cinfo.isMultiStyles());
      model.setSeparated(cinfo.isSeparatedGraph());
      model.setWaterfall(GraphTypeUtil.isWaterfall(cinfo));
      model.setWordCloud(GraphTypeUtil.isWordCloud(cinfo));
      model.setMapType(cinfo.getMeasureMapType() == null ? "" : cinfo.getMeasureMapType());
      model.setSupportsGroupFields(cinfo.supportsGroupFields());

      if(cinfo instanceof VSChartInfo) {
         model.setMultiStyles(((VSChartInfo) cinfo).isDesignMultiStyles());
         model.setSeparated(((VSChartInfo) cinfo).isDesignSeparated());
         ColumnSelection geoColumns = ((VSChartInfo) cinfo).getGeoColumns();
         int count = geoColumns.getAttributeCount();

         for(int i = 0; i < count; i++) {
            DataRef dataRef = geoColumns.getAttribute(i);

            if(dataRef instanceof ChartRef) {
               ChartRef geoRef = (ChartRef) dataRef;

               model.addGeoCol(createRefModel(geoRef, cinfo,
                  new OriginalDescriptor(OriginalDescriptor.GEO_COL, i)));
            }
            else {
               model.addGeoCol(dataRefService.createDataRefModel(dataRef));
            }
         }
      }

      if(cinfo instanceof MapInfo) {
         ChartRef[] geoRefs = ((MapInfo) cinfo).getGeoFields();

         for(int i = 0; i < geoRefs.length; i++) {
            model.addGeoField(createRefModel(geoRefs[i], cinfo,
               new OriginalDescriptor(OriginalDescriptor.GEO, i)));
         }
      }
      else if(cinfo instanceof CandleChartInfo) {
         CandleChartInfo candleInfo = (CandleChartInfo) cinfo;

         if(candleInfo.getCloseField() != null) {
            model.setCloseField(
               createRefModel(candleInfo.getCloseField(), cinfo,
                              new OriginalDescriptor(OriginalDescriptor.CLOSE)));
         }

         if(candleInfo.getOpenField() != null) {
            model.setOpenField(
               createRefModel(candleInfo.getOpenField(), cinfo,
                              new OriginalDescriptor(OriginalDescriptor.OPEN)));
         }

         if(candleInfo.getHighField() != null) {
            model.setHighField(
               createRefModel(candleInfo.getHighField(), cinfo,
                              new OriginalDescriptor(OriginalDescriptor.HIGH)));
         }

         if(candleInfo.getLowField() != null) {
            model.setLowField(
               createRefModel(candleInfo.getLowField(), cinfo,
                              new OriginalDescriptor(OriginalDescriptor.LOW)));
         }
      }
      else if(cinfo instanceof RelationChartInfo) {
         RelationChartInfo relationInfo = (RelationChartInfo) cinfo;

         if(relationInfo.getSourceField() != null) {
            model.setSourceField(createRefModel(relationInfo.getSourceField(), cinfo,
                                                new OriginalDescriptor(OriginalDescriptor.SOURCE)));
         }

         if(relationInfo.getTargetField() != null) {
            model.setTargetField(createRefModel(relationInfo.getTargetField(), cinfo,
               new OriginalDescriptor(OriginalDescriptor.TARGET)));
         }
      }
      else if(cinfo instanceof GanttChartInfo) {
         GanttChartInfo ganttInfo = (GanttChartInfo) cinfo;

         if(ganttInfo.getStartField() != null) {
            model.setStartField(createRefModel(ganttInfo.getStartField(), cinfo,
                                                new OriginalDescriptor(OriginalDescriptor.START)));
         }

         if(ganttInfo.getEndField() != null) {
            model.setEndField(createRefModel(ganttInfo.getEndField(), cinfo,
               new OriginalDescriptor(OriginalDescriptor.END)));
         }

         if(ganttInfo.getMilestoneField() != null) {
            model.setMilestoneField(createRefModel(ganttInfo.getMilestoneField(), cinfo,
               new OriginalDescriptor(OriginalDescriptor.MILESTONE)));
         }

         if(ganttInfo.getProgressField() != null) {
            model.setProgressField(createRefModel(ganttInfo.getProgressField(), cinfo,
               new OriginalDescriptor(OriginalDescriptor.PROGRESS)));
         }

         if(ganttInfo.getBaselineStartField() != null) {
            model.setBaselineStartField(createRefModel(ganttInfo.getBaselineStartField(), cinfo,
               new OriginalDescriptor(OriginalDescriptor.BASELINE_START)));
         }

         if(ganttInfo.getBaselineEndField() != null) {
            model.setBaselineEndField(createRefModel(ganttInfo.getBaselineEndField(), cinfo,
               new OriginalDescriptor(OriginalDescriptor.BASELINE_END)));
         }

         if(ganttInfo.getTaskIdField() != null) {
            model.setTaskIdField(createRefModel(ganttInfo.getTaskIdField(), cinfo,
               new OriginalDescriptor(OriginalDescriptor.TASK_ID)));
         }

         if(ganttInfo.getPredecessorField() != null) {
            model.setPredecessorField(createRefModel(ganttInfo.getPredecessorField(), cinfo,
               new OriginalDescriptor(OriginalDescriptor.PREDECESSOR)));
         }

         if(ganttInfo.getLinkTypeField() != null) {
            model.setLinkTypeField(createRefModel(ganttInfo.getLinkTypeField(), cinfo,
               new OriginalDescriptor(OriginalDescriptor.LINK_TYPE)));
         }

         if(ganttInfo.getLagField() != null) {
            model.setLagField(createRefModel(ganttInfo.getLagField(), cinfo,
               new OriginalDescriptor(OriginalDescriptor.LAG)));
         }

         // null color is the default gray
         model.setBaselineColor(ganttInfo.getBaselineColor() == null ? null :
                                   "#" + Tool.colorToHTMLString(ganttInfo.getBaselineColor()));
         model.setBaselineFollowsBar(ganttInfo.isBaselineFollowsBar());
         model.setShowCriticalPath(ganttInfo.isShowCriticalPath());
      }

      model.setSupportsPathField(cinfo.supportsPathField());
      ChartRef pathField = cinfo.getPathField();

      if(pathField != null) {
         model.setPathField(createRefModel(pathField, cinfo,
            new OriginalDescriptor(OriginalDescriptor.PATH)));
      }

      model.setPointLine(plot.isPointLine());
      model.setStackMeasures(plot.isStackMeasures());
      fixColorChanged(model, getVizContext());
      loadDirectionFrames(model, cinfo);

      // Populate text layout
      model.setTextLayout(TextLayoutModel.fromDomain(plot.getTextLayout()));

      // Populate text fields from chart-level textLayoutFields
      List<AestheticInfo> tfs = new ArrayList<>();

      for(AestheticRef ref : ((AbstractChartInfo) cinfo).getTextLayoutFields()) {
         tfs.add(aesService.createAestheticInfo(ref, cinfo,
            new OriginalDescriptor(OriginalDescriptor.TEXT)));
      }

      model.setTextFields(tfs);

      return model;
   }

   // the up and down frames reach the editor only while direction colors draw
   private void loadDirectionFrames(ChartBindingModel model, ChartInfo cinfo) {
      if(!VSChartDirectionColors.draws(getVizContext(), cinfo)) {
         return;
      }

      // draws() holds only with both frames stored
      AbstractChartInfo info = (AbstractChartInfo) cinfo;
      model.setUpColorFrame(visualService.createVisualFrameModel(info.getUpColorFrameWrapper()));
      model.setDownColorFrame(
         visualService.createVisualFrameModel(info.getDownColorFrameWrapper()));
   }

   private void updateDirectionFrames(ChartBindingModel model, ChartInfo ncinfo) {
      if(!(ncinfo instanceof AbstractChartInfo)) {
         return;
      }

      AbstractChartInfo info = (AbstractChartInfo) ncinfo;

      if(model.getUpColorFrame() != null && info.getUpColorFrameWrapper() != null) {
         info.setUpColorFrameWrapper(visualService.updateVisualFrameWrapper(
            info.getUpColorFrameWrapper(), model.getUpColorFrame()));
      }

      if(model.getDownColorFrame() != null && info.getDownColorFrameWrapper() != null) {
         info.setDownColorFrameWrapper(visualService.updateVisualFrameWrapper(
            info.getDownColorFrameWrapper(), model.getDownColorFrame()));
      }
   }

   // check for default color and set color changed.
   static void fixColorChanged(ChartBindingModel model, VizContext ctx) {
      List<ChartRefModel> xfields = model.getXFields().stream()
         .filter(f -> f instanceof ChartAggregateRefModel).collect(Collectors.toList());
      List<ChartRefModel> yfields = model.getYFields().stream()
         .filter(f -> f instanceof ChartAggregateRefModel).collect(Collectors.toList());

      if(yfields.size() > 0) {
         fixColorChanged(model, yfields, ctx);
      }
      else {
         fixColorChanged(model, xfields, ctx);
      }
   }

   private static void fixColorChanged(ChartBindingModel model, List<ChartRefModel> yfields,
                                       VizContext ctx)
   {
      final Color[] palette = VSChartPaletteDefaults.staticPalette(ctx);
      final int n = palette.length;

      for(int i = 0; i < yfields.size(); i++ ) {
         ColorFrameModel colorFrame = ((ChartAggregateRefModel) yfields.get(i)).getColorFrame();

         if(colorFrame instanceof StaticColorModel) {
            String color = ((StaticColorModel) colorFrame).getColor();

            // GraphGenerator.fixShapeFrame checks if color has changed to see if color
            // should be applied on image. this condition matches the logic for applyColor.
            // (61437)
            if(model.isMultiStyles()) {
               if(!color.equals(Tool.toString(palette[0]))) {
                  colorFrame.setChanged(true);
               }
            }
            else if(!color.equals(Tool.toString(palette[i % n]))) {
               colorFrame.setChanged(true);
            }
         }
      }
   }

   public ChartInfo updateChartInfo(ChartBindingModel model, ChartInfo ocinfo, ChartInfo ncinfo,
                                    ChartDescriptor descriptor)
   {
      ncinfo.setMultiStyles(model.isMultiStyles());
      ncinfo.setSeparatedGraph(model.isSeparated());
      ncinfo.setMeasureMapType(model.getMapType());
      ncinfo.removeXFields();
      ncinfo.removeYFields();
      ncinfo.removeGroupFields();
      VSDataRef[] aggs = ocinfo.getAggregateRefs();
      List<XDimensionRef> dims = getAllDimensions(ocinfo);
      Map<String, VSAggregateRef> fixAggVariableInDimMap = new HashMap<>();
      Map<String, String> fixDimVariableInAggMap = new HashMap<>();

      for(ChartRef ref : getChartRefs(model.getXFields(), ocinfo)) {
         VSUtil.fixVariableAggInDim(fixAggVariableInDimMap, aggs, ref);
         VSUtil.fixVariableDimInAgg(fixDimVariableInAggMap, dims, ref);
         ncinfo.addXField(ref);
      }

      for(ChartRef ref : getChartRefs(model.getYFields(), ocinfo)) {
         VSUtil.fixVariableAggInDim(fixAggVariableInDimMap, aggs, ref);
         VSUtil.fixVariableDimInAgg(fixDimVariableInAggMap, dims, ref);
         ncinfo.addYField(ref);
      }

      for(ChartRef ref : getChartRefs(model.getGroupFields(), ocinfo)) {
         VSUtil.fixVariableAggInDim(fixAggVariableInDimMap, aggs, ref);
         VSUtil.fixVariableDimInAgg(fixDimVariableInAggMap, dims, ref);
         ncinfo.addGroupField(ref);
      }

      if(ncinfo instanceof VSChartInfo) {
         VSChartInfo vsChartInfo = (VSChartInfo) ncinfo;
         ColumnSelection columns = vsChartInfo.getGeoColumns();
         columns.removeAllAttributes();
         List<DataRefModel> refModel = model.getGeoCols();

         for(DataRefModel ref : refModel) {
            if(ref instanceof ChartRefModel) {
               columns.addAttribute(refService.pasteChartRef(ocinfo, (ChartRefModel) ref));
            }
            else {
               columns.addAttribute(ref.createDataRef());
            }
         }
      }

      if(ncinfo instanceof MapInfo) {
         MapInfo mapInfo = (MapInfo) ncinfo;
         mapInfo.removeGeoFields();

         for(ChartRef ref : getChartRefs(model.getGeoFields(), ocinfo)) {
            mapInfo.addGeoField(ref);
         }
      }

      if(ncinfo instanceof CandleChartInfo) {
         CandleChartInfo candleInfo = (CandleChartInfo) ncinfo;
         candleInfo.setCloseField(refService.pasteChartRef(ocinfo, model.getCloseField()));
         candleInfo.setOpenField(refService.pasteChartRef(ocinfo, model.getOpenField()));
         candleInfo.setHighField(refService.pasteChartRef(ocinfo, model.getHighField()));
         candleInfo.setLowField(refService.pasteChartRef(ocinfo, model.getLowField()));
      }
      else if(ncinfo instanceof RelationChartInfo) {
         RelationChartInfo relationInfo = (RelationChartInfo) ncinfo;
         relationInfo.setSourceField(refService.pasteChartRef(ocinfo, model.getSourceField()));
         relationInfo.setTargetField(refService.pasteChartRef(ocinfo, model.getTargetField()));
      }
      else if(ncinfo instanceof GanttChartInfo) {
         GanttChartInfo ganttInfo = (GanttChartInfo) ncinfo;
         ganttInfo.setStartField(refService.pasteChartRef(ocinfo, model.getStartField()));
         ganttInfo.setEndField(refService.pasteChartRef(ocinfo, model.getEndField()));
         ganttInfo.setMilestoneField(refService.pasteChartRef(ocinfo, model.getMilestoneField()));
         ganttInfo.setProgressField(refService.pasteChartRef(ocinfo, model.getProgressField()));
         ganttInfo.setBaselineStartField(
            refService.pasteChartRef(ocinfo, model.getBaselineStartField()));
         ganttInfo.setBaselineEndField(
            refService.pasteChartRef(ocinfo, model.getBaselineEndField()));
         ganttInfo.setTaskIdField(refService.pasteChartRef(ocinfo, model.getTaskIdField()));
         ganttInfo.setPredecessorField(
            refService.pasteChartRef(ocinfo, model.getPredecessorField()));
         ganttInfo.setLinkTypeField(refService.pasteChartRef(ocinfo, model.getLinkTypeField()));
         ganttInfo.setLagField(refService.pasteChartRef(ocinfo, model.getLagField()));
         ganttInfo.setBaselineColor(getBaselineColor(model.getBaselineColor()));
         ganttInfo.setBaselineFollowsBar(model.isBaselineFollowsBar());
         ganttInfo.setShowCriticalPath(model.isShowCriticalPath());
      }

      ncinfo.setPathField(refService.pasteChartRef(ocinfo, model.getPathField()));
      ncinfo.updateChartType(!model.isMultiStyles());
      aesService.updateVisualFrames(model, ocinfo, ncinfo);
      updateDirectionFrames(model, ncinfo);
      GraphUtil.fixVisualFrames(ncinfo, getVizContext());
      AestheticInfo ainfo = model.getColorField();

      if(ainfo != null) {
         ChartRef color = refService.pasteChartRef(ocinfo, ainfo.getDataInfo());
         VSUtil.fixVariableAggInDim(fixAggVariableInDimMap, aggs, color);
         VSUtil.fixVariableDimInAgg(fixDimVariableInAggMap, dims, color);
         ncinfo.getColorField().setDataRef(color);
      }

      if(model.getTextLayout() != null) {
         inetsoft.uql.viewsheet.graph.TextLayout oldLayout =
            descriptor.getPlotDescriptor().getTextLayout();
         inetsoft.uql.viewsheet.graph.TextLayout newLayout = model.getTextLayout().toDomain();

         // The Format panel writes a STATIC item's inline font/color directly to the runtime
         // layout (FormatPainterService.writeToStaticLayoutItems), but the binding editor's model
         // is not refreshed afterward. A subsequent round-trip (e.g. reopening the Format panel)
         // would send that stale model back and toDomain() would rebuild the layout without the
         // panel-set formatting. Carry it over from the old layout. Symmetric with the field
         // carry-over below; shared with the per-aggregate net in ChangeChartAestheticService.
         inetsoft.uql.viewsheet.graph.TextLayout.carryStaticItemFormatting(oldLayout, newLayout);
         descriptor.getPlotDescriptor().setTextLayout(newLayout);
      }

      // Rebuild chart-level textLayoutFields from the model via the aesthetic paste path
      if(model.getTextFields() != null) {
         AbstractChartInfo aci = (AbstractChartInfo) ncinfo;
         List<AestheticRef> refs = new ArrayList<>();
         List<AestheticRef> old = aci.getTextLayoutFields();

         for(int i = 0; i < model.getTextFields().size(); i++) {
            AestheticRef base = i < old.size() ? old.get(i) : null;
            AestheticRef pasted = aesService.pasteAestheticRef(ncinfo, base, model.getTextFields().get(i));

            // The binding model doesn't carry the per-field CompositeTextFormat, so a model
            // round-trip (e.g. opening the Format panel via changeChartAesthetic) would rebuild
            // the ref and wipe panel-set field formatting. Carry it over from the old ref.
            if(base != null && base.getDataRef() instanceof ChartRef
               && pasted != null && pasted.getDataRef() instanceof ChartRef)
            {
               inetsoft.uql.viewsheet.graph.CompositeTextFormat oldFmt =
                  ((ChartRef) base.getDataRef()).getTextFormat();

               if(oldFmt != null) {
                  ((ChartRef) pasted.getDataRef()).setTextFormat(oldFmt);
               }
            }

            refs.add(pasted);
         }

         aci.setTextLayoutFields(refs);
      }

      GraphFormatUtil.fixDefaultNumberFormat(descriptor, ncinfo);

      return ncinfo;
   }

   private List<XDimensionRef> getAllDimensions(ChartInfo info) {
      List<XDimensionRef> list = new ArrayList<>();
      getAllDimensions(info.getBindingRefs(true), list);
      getAllDimensions(info.getAestheticRefs(true), list);

      return list;
   }

   private void getAllDimensions(DataRef[] refs, List<XDimensionRef> list) {
      for(DataRef ref : refs) {
         if(ref instanceof XDimensionRef) {
            list.add((XDimensionRef) ref);
         }
         else if(ref instanceof AestheticRef) {
            DataRef ref0 = ((AestheticRef) ref).getDataRef();

            if(ref0 instanceof XDimensionRef) {
               list.add((XDimensionRef) ref0);
            }
         }
      }
   }

   /**
    * Get the chart refs
    * @param refModels the chart data infos of the model.
    * @param cinfo the chart info.
    * @return the chart ref list.
    */
   private List<ChartRef> getChartRefs(List<ChartRefModel> refModels, ChartInfo cinfo) {
      return refModels.stream()
         .map((refModel) -> refService.pasteChartRef(cinfo, refModel))
         .collect(Collectors.toList());
   }

   private ChartRefModel createRefModel(ChartRef ref,
                                        ChartInfo cinfo,
                                        OriginalDescriptor desc)
   {
      ChartRefModel cmodel = refService.createRefModel(ref, cinfo, desc);
      loadOptionModel(cmodel);

      if(ref instanceof ChartAggregateRef) {
         ChartAggregateRefModel aggModel = (ChartAggregateRefModel) cmodel;
         ChartAggregateRef aggRef = (ChartAggregateRef) ref;
         loadVisualFrames(aggModel, cinfo, aggRef);

         aggModel.setTextLayout(TextLayoutModel.fromDomain(aggRef.getTextLayout()));

         // Populate per-aggregate text fields from textLayoutFields
         List<AestheticInfo> atfs = new ArrayList<>();

         for(AestheticRef tref : aggRef.getTextLayoutFields()) {
            atfs.add(aesService.createAestheticInfo(tref, cinfo,
               new OriginalDescriptor(OriginalDescriptor.TEXT, desc)));
         }

         aggModel.setTextFields(atfs);

         if(GraphTypeUtil.isWaterfall(cinfo)) {
            ColorFrameModel csummary = visualService.createVisualFrameModel(
               aggRef.getSummaryColorFrameWrapper());
            csummary.setSummary(true);
            aggModel.setSummaryColorFrame(csummary);

            TextureFrameModel tsummary = visualService.createVisualFrameModel(
               aggRef.getSummaryTextureFrameWrapper());
            tsummary.setSummary(true);
            aggModel.setSummaryTextureFrame(tsummary);
         }
      }

      return cmodel;
   }

   private void loadVisualFrames(ChartAestheticModel model, ChartInfo cinfo,
                                 ChartBindable bindable)
   {
      aesService.loadVisualFrames(model, cinfo, bindable);

      loadVisualFrameModel(model.getColorField());
      loadVisualFrameModel(model.getShapeField());
      loadVisualFrameModel(model.getSizeField());
      loadVisualFrameModel(model.getTextField());

      if(GraphTypes.isRelation(cinfo.getChartType())) {
         loadVisualFrameModel(model.getNodeColorField());
         loadVisualFrameModel(model.getNodeSizeField());
      }
   }

   private void loadVisualFrameModel(AestheticInfo aesInfo) {
      if(aesInfo == null || aesInfo.getDataInfo() == null) {
         return;
      }

      loadOptionModel(aesInfo.getDataInfo());
   }

   private void loadOptionModel(ChartRefModel cmodel) {
      this.sortOptionModel = sortOptionModel == null ? createSortOptionModel() : sortOptionModel;

      if(cmodel instanceof ChartDimensionRefModel) {
         ((ChartDimensionRefModel) cmodel).setSortOptionModel(this.sortOptionModel);
      }
      else if(cmodel instanceof ChartAggregateRefModel) {
         FormulaOptionModel formulaOptionModel
            = createFormulaOptionModel((BAggregateRefModel) cmodel);
         ((ChartAggregateRefModel) cmodel).setFormulaOptionModel(formulaOptionModel);
      }
   }

   /**
    * chart info
    * vs: need runtime aggrs---adhoc side: don't need runtime aggrs
    */
   protected final List<Map<String, String>> getAggregateRefs(ChartInfo cinfo) {
      List<Map<String, String>> aggregateRefs = new ArrayList();
      HashMap<String, Integer> typeMap = aesService.getAggregateRtType(cinfo);
      DataRef[] dataRefs =  cinfo.getFields();

      for(DataRef ref : dataRefs) {
         if(!(ref instanceof XAggregateRef)) {
            continue;
         }

         Map<String, String> map = new HashMap<>();
         ChartAggregateRefModel aggregateRefModel =
            new ChartAggregateRefModel((ChartAggregateRef) ref, cinfo);
         String fullName = ((XAggregateRef) ref).getFullName(false);

         if(typeMap != null && typeMap.containsKey(fullName)) {
            aggregateRefModel.setRTChartType(typeMap.get(fullName));
         }

         String label = !"".equals(aggregateRefModel.getOriFullName()) &&
            aggregateRefModel.getOriFullName() != null ? aggregateRefModel.getOriFullName() :
            aggregateRefModel.getFullName();
         map.put("label", label);
         map.put("value", label);

         if(!aggregateRefs.contains(map)) {
            aggregateRefs.add(map);
         }
      }

      return aggregateRefs;
   }

   // the Gantt baseline strip color of a hex string, null (the default gray) when it is
   // blank or malformed
   private static Color getBaselineColor(String hex) {
      if(hex == null) {
         return null;
      }

      try {
         return Tool.getColorFromHexString(hex);
      }
      catch(RuntimeException ex) {
         LOG.warn("Invalid Gantt baseline color: {}", hex);
         return null;
      }
   }

   protected abstract SortOptionModel createSortOptionModel();

   protected abstract FormulaOptionModel createFormulaOptionModel(BAggregateRefModel cmodel);

   protected final ChartRefModelFactoryService refService;
   protected final ChartAestheticService aesService;
   private final DataRefModelFactoryService dataRefService;
   private final VisualFrameModelFactoryService visualService;
   private SortOptionModel sortOptionModel;
   private static final Logger LOG = LoggerFactory.getLogger(ChartInfoModelBuilder.class);
}
