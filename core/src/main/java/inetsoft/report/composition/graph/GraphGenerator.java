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
package inetsoft.report.composition.graph;

import inetsoft.graph.*;
import inetsoft.graph.aesthetic.*;
import inetsoft.graph.coord.*;
import inetsoft.graph.data.*;
import inetsoft.graph.element.*;
import inetsoft.graph.geometry.ElementGeometry;
import inetsoft.graph.guide.axis.CompactDates;
import inetsoft.graph.guide.form.*;
import inetsoft.graph.guide.legend.LegendGroup;
import inetsoft.graph.internal.GDefaults;
import inetsoft.graph.internal.GTool;
import inetsoft.graph.scale.*;
import inetsoft.graph.schema.*;
import inetsoft.graph.visual.CircularVOText;
import inetsoft.graph.visual.ElementVO;
import inetsoft.report.StyleConstants;
import inetsoft.report.composition.execution.VSAQuery;
import inetsoft.report.composition.graph.calc.AbstractColumn;
import inetsoft.report.composition.graph.calc.ChangeColumn;
import inetsoft.report.composition.graph.calc.ChangeCalc;
import inetsoft.report.composition.region.ChartArea;
import inetsoft.report.filter.*;
import inetsoft.report.internal.GraphColumns;
import inetsoft.report.internal.graph.ChangeChartProcessor;
import inetsoft.report.internal.table.TableFormat;
import inetsoft.sree.SreeEnv;
import inetsoft.uql.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.AssetUtil;
import inetsoft.uql.erm.*;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.util.XUtil;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.graph.TextLayout;
import inetsoft.uql.viewsheet.graph.TextLayoutItem;
import inetsoft.uql.viewsheet.graph.aesthetic.BrushingColor;
import inetsoft.uql.viewsheet.graph.aesthetic.CategoricalColorFrameContext;
import inetsoft.uql.viewsheet.graph.aesthetic.VisualFrameWrapper;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.util.*;
import inetsoft.util.css.CSSDictionary;
import inetsoft.util.log.LogLevel;
import org.apache.commons.lang3.ArrayUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.*;
import java.awt.geom.Dimension2D;
import java.text.*;
import java.util.*;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static inetsoft.uql.viewsheet.graph.GraphTypes.*;

/**
 * GraphGenerator generates element graph.
 *
 * @version 10.0
 * @author InetSoft Technology Corp
 */
public abstract class GraphGenerator {
   /**
    * Element hint set on a marked stacked area with a single stack layer, which draws and reads
    * as the plain area.
    */
   public static final String SINGLE_STACK_LAYER = "_single_stack_layer_";

   /**
    * Get the graph generator.
    */
   public static GraphGenerator getGenerator(
      ChartVSAssemblyInfo chart, DataSet adata, DataSet data, VariableTable vars, DataSet vdata,
      int sourceType, Dimension size)
   {
      VSChartInfo info = chart.getVSChartInfo();
      ChartDescriptor desc = chart.getRTChartDescriptor() == null ?
         chart.getChartDescriptor() : chart.getRTChartDescriptor();
      DateComparisonInfo dateComparison =
         DateComparisonUtil.getDateComparison(chart, chart.getViewsheet());
      prepareDataSet(info, data, adata, desc, dateComparison);
      GraphUtil.fixDefaultFormat(info, desc, data);

      // radar? always not separated
      if(info instanceof RadarVSChartInfo) {
         return new RadarGraphGenerator(chart, adata, data, vars, vdata, sourceType, size);
      }
      // stock? always not separated
      else if(info instanceof StockVSChartInfo) {
         return new StockGraphGenerator(chart, adata, data, vars, vdata, sourceType, size);
      }
      // candle? always not separated
      else if(info instanceof CandleVSChartInfo) {
         return new CandleGraphGenerator(chart, adata, data, vars, vdata, sourceType, size);
      }
      else if(info instanceof VSMapInfo) {
         return new MapGenerator(chart, adata, data, vars, vdata, sourceType, size);
      }
      else if(info instanceof GanttVSChartInfo) {
         return new GanttGraphGenerator(chart, adata, data, vars, vdata, sourceType, size);
      }
      // separated?
      else if(info.isSeparatedGraph()) {
         return new SeparateGraphGenerator(chart, adata, data, vars, vdata, sourceType, size);
      }

      return new DefaultGraphGenerator(chart, adata, data, vars, vdata, sourceType, size);
   }

   /**
    * Get the graph generator.
    */
   public static GraphGenerator getGenerator(ChartInfo info, ChartDescriptor desc, String vsrc,
                                             DataSet adata, DataSet data, VariableTable vars,
                                             int sourceType, Dimension size)
   {
      ((AbstractChartInfo) info).fixTimeSeries();
      prepareDataSet(info, data, adata, desc, null);
      GraphUtil.fixDefaultFormat(info, desc, data);

      // radar? always not separated
      if(info instanceof RadarChartInfo) {
         return new RadarGraphGenerator(info, desc, adata, data, vars, vsrc, sourceType, size);
      }
      // stock? always not separated
      else if(info instanceof StockChartInfo) {
         return new StockGraphGenerator(info, desc, adata, data, vars, vsrc, sourceType, size);
      }
      // candle? always not separated
      else if(info instanceof CandleChartInfo) {
         return new CandleGraphGenerator(info, desc, adata, data, vars, vsrc, sourceType, size);
      }
      else if(info instanceof MapInfo) {
         return new MapGenerator(info, desc, adata, data, vars, vsrc, sourceType, size);
      }
      else if(info instanceof GanttChartInfo) {
         return new GanttGraphGenerator(info, desc, adata, data, vars, vsrc, sourceType, size);
      }
      // separated?
      else if(info.isSeparatedGraph()) {
         return new SeparateGraphGenerator(info, desc, adata, data, vars, vsrc, sourceType, size);
      }

      return new DefaultGraphGenerator(info, desc, adata, data, vars, vsrc, sourceType, size);
   }

   /**
    * Create one combined color frame for graph, from the classic palette.
    */
   public static ColorFrame createCombinedColorFrame(EGraph graph) {
      return createCombinedColorFrame(graph, CategoricalColorFrame.COLOR_PALETTE);
   }

   /**
    * Create one combined color frame for graph.
    * @param palette the colors to take, in order, one per element.
    */
   public static ColorFrame createCombinedColorFrame(EGraph graph, List<Color> palette) {
      Set<String> vars = new HashSet<>();
      int cnt = graph.getElementCount();

      if(cnt <= 1) {
         return null;
      }

      for(int i = 0; i < graph.getElementCount(); i++) {
         GraphElement elem = graph.getElement(i);
         // don't use getVarCount() so we can ignore SchemaElement too (BoxPlot)
         int vcnt = elem.getVars().length;

         // multi-var chart? do nothing
         if(vcnt != 1) {
            return null;
         }

         vars.add(elem.getVar(0));
      }

      // bound to the same column, ignore
      if(vars.size() == 1) {
         return null;
      }

      // create one categorical color frame
      String[] names = new String[vars.size()];
      vars.toArray(names);
      Color[] colors = new Color[names.length];
      int max = palette.size();

      for(int i = 0; i < colors.length; i++) {
         colors[i] = palette.get(i % max);
      }

      CategoricalColorFrame frame = new CategoricalColorFrame();
      frame.init(names, colors);
      return frame;
   }

   /**
    * Create element graph internally.
    */
   protected abstract void createEGraph0();

   /**
    * The stage a marked funnel orders its colours by, from the top, or null.
    */
   XDimensionRef getFunnelStage() {
      return cstrategy.getFunnelStage();
   }

   /**
    * The deepest Y level a Gantt shows when its axis has level controls, -1 for any other chart or
    * a Gantt drawn without them.
    */
   int getGanttLevel() {
      return -1;
   }

   /**
    * Get the axis descriptor of a column.
    */
   protected abstract AxisDescriptor getAxisDescriptor(String col);

   /**
    * Constructor.
    * @param chart the specified chart.
    * @param adata the data generated without brushing, null if no brushing.
    * @param data the data generated with brushing.
    * @param vars the specified variable table.
    */
   protected GraphGenerator(ChartVSAssemblyInfo chart, DataSet adata, DataSet data,
                            VariableTable vars, DataSet vdata, int sourceType, Dimension size)
   {
      super();

      this.vizContext = VizContext.of(chart);
      this.chartFormat = chart.getFormat();
      this.chartPadding = chart.getPadding();
      this.companionBrushing = resolveCompanionBrushing(vizContext);
      this.graphSize = size;
      this.bconds = chart.getBrushConditionList(null, false);
      this.zconds = chart.getZoomConditionList(null);
      adata = getFixedDataSet(chart.getVSChartInfo(), adata, true);
      data = getFixedDataSet(chart.getVSChartInfo(), data, false);
      this.origInfo = chart.getVSChartInfo();
      this.info = getFixedInfo(chart.getVSChartInfo(), data);
      this.desc = chart.getRTChartDescriptor() == null ?
         chart.getChartDescriptor() : chart.getRTChartDescriptor();
      this.desc0 = chart.getChartDescriptor();
      this.dateComparison = DateComparisonUtil.getDateComparison(chart, chart.getViewsheet());
      ChartDescriptor desc = chart.getRTChartDescriptor() == null ?
         chart.getChartDescriptor() : chart.getRTChartDescriptor();
      desc.setSortOthersLast(info);

      // check for discrete measures and if found, wrap dataset with an aliased dataset.
      adata = getDiscreteMeasureDataSet(adata, this.info);
      data = getDiscreteMeasureDataSet(data, this.info);
      vdata = getDiscreteMeasureDataSet(vdata, this.info);

      this.adata = getDataSet(adata);
      this.odata = getDataSet(data);
      adata = (DataSet) (adata == null ? null : adata.clone());
      data = data == null ? null : data.clone(true);
      this.data = getBrushDataSet(adata, data);
      this.vars = vars;
      this.graph = new EGraph();
      this.vs = chart.getViewsheet();
      VSAssembly assembly = vs == null ? null : vs.getAssembly(chart.getName());
      this.cubeType = assembly == null ? null : VSAQuery.getCubeType(assembly);
      // True for full-data renders (regular or brushed). False for filtered renders such as data
      // tip and flyover, which set TipConditionList on the assembly before execution. Used to
      // prevent a depleted CategoricalShapeFrame cmap from being written to the shared context.
      // adata != null means brushing is active; getBrushDataSet merges all rows so the shape frame
      // cmap will not be depleted even if a tip condition is also present.
      final boolean hasFullData = adata != null ||
         assembly == null || assembly.getTipConditionList() == null;

      xdims = new ArrayList<>();
      xmeasures = new ArrayList<>();
      ydims = new ArrayList<>();
      ymeasures = new ArrayList<>();
      xdimlabels = new HashMap<>();
      ydimlabels = new HashMap<>();
      xmeasurelabels = new HashMap<>();
      ymeasurelabels = new HashMap<>();
      scales = new HashMap<>();
      rotatedCoords = new HashSet<>();

      if(adata != null) {
         adata = (DataSet) adata.clone();
         adata.prepareCalc(null, null, true);
      }

      if(data != null) {
         data.prepareCalc(null, null, true);
      }

      // fdata is used to initialize the visual frame
      DataSet fdata = adata == null ? data : adata;

      synchronized(info) {
         // frames and colors are read from the context while the visitors are built and the
         // graph is created, so bind for exactly that long and restore on exit
         try(CategoricalColorFrameContext.Scope scope = bindColorContext()) {
            // create color frame
            boolean global = !info.isMultiAesthetic();
            String vsrc = GraphUtil.getVisualSource(chart);

            cstrategy = new VSColorFrameStrategy(info, vizContext);
            // the visitor clones the frames as it is built, so decide first
            cstrategy.setDarkRamp(DivergingRamps.drawsDarkRamp(
               info, desc, chartFormat, vizContext, graphSize));
            XDimensionRef funnelStage = info instanceof VSChartInfo ?
               FunnelColorOrder.stage(vizContext, (VSChartInfo) info) : null;

            if(funnelStage != null) {
               cstrategy.setFunnelOrder(funnelStage, FunnelColorOrder.standalone(
                  (VSChartInfo) info, chart.getViewsheet(), chart.getAbsoluteName(), sourceType));
            }

            cvisitor = new VSFrameVisitor(info, fdata, cstrategy, global, vdata, cubeType, vsrc,
               sourceType, dateComparison, getFrameInitializer());

            if(vars != null) {
               try {
                  setQuerySandbox(vars.get("querySandbox"));
                  vars.remove("querySandbox");
               }
               catch(Exception ex) {
               }
            }

            // the base frame, so highlight and brushing wrap the direction colours
            if(VSChartDirectionColors.draws(vizContext, info)) {
               setColorFrame(createDirectionColorFrame());
               directionColors = true;
            }

            applyHighlight();
            applyBrushing();

            // create shape frame
            shpstrategy = new VSShapeFrameStrategy(info);
            // Pass hasFullData=false for filtered renders (data tip / flyover) so that a depleted
            // CategoricalShapeFrame cmap is not written back to the shared context.
            shpvisitor = new VSFrameVisitor(info, fdata, shpstrategy, global,
               vdata, cubeType, vsrc, sourceType, hasFullData,
               assembly == null ? null : assembly.getAbsoluteName(),
               hasFullData ? null : getTipParent(assembly), getFrameInitializer());
            // create texture frame
            tstrategy = new VSTextureFrameStrategy(info);
            tvisitor = new VSFrameVisitor(info, fdata, tstrategy, global, vdata,
               cubeType, vsrc, sourceType, getFrameInitializer());
            // create line frame
            lnstrategy = new VSLineFrameStrategy(info);
            lnvisitor = new VSFrameVisitor(info, fdata, lnstrategy, global, vdata,
               cubeType, vsrc, sourceType, getFrameInitializer());
            // create size frame
            szstrategy = new VSSizeFrameStrategy(info);
            szvisitor = new VSFrameVisitor(info, fdata, szstrategy, global, null,
               cubeType, vsrc, sourceType, getFrameInitializer());
            // create text frame
            txtstrategy = new VSTextFrameStrategy(info);
            txtvisitor = new VSFrameVisitor(info, fdata, txtstrategy, global, null,
               cubeType, vsrc, sourceType, getFrameInitializer());
            maxMode = vs != null && vs.isMaxMode();
         }
      }
   }

   /**
    * Bind the color context to this chart's viewsheet: its shared frames, and the fixed colors of
    * the color column(s). A chart with no viewsheet leaves any enclosing binding untouched.
    */
   private CategoricalColorFrameContext.Scope bindColorContext() {
      if(vs == null) {
         return () -> { };
      }

      final CategoricalColorFrameContext.Scope scope = CategoricalColorFrameContext.bind(vs);
      final CategoricalColorFrameContext context = CategoricalColorFrameContext.getContext();

      if(info.isMultiAesthetic()) {
         List<Map<String, Color>> colorMaps = new ArrayList<>();

         for(ChartRef ref : info.getBindingRefs(true)) {
            if(ref instanceof ChartAggregateRef) {
               if(((ChartAggregateRef) ref).getColorField() != null) {
                  final AestheticRef colorField = ((ChartAggregateRef) ref).getColorField();
                  colorMaps.add(vs.getDimensionColors(colorField.getFullName()));

                  if(context.getSharedPalette().isEmpty()) {
                     context.setSharedPalette(vs.getSharedPalette(colorField.getFullName()));
                  }
               }
            }
         }

         if(colorMaps.size() > 0) {
            Map<String, Color> mergedMap = colorMaps.stream().reduce(new HashMap<>(), (a, b) -> {
               a.putAll(b);
               return a;
            });

            context.setDimensionColors(mergedMap);
         }
      }
      else {
         AbstractChartInfo.getAestheticRefs(info)
            .stream().filter(a -> a.getVisualFrame() instanceof CategoricalColorFrame)
            .findFirst()
            .ifPresent(colorField -> {
               String name = colorField.getFullName();
               context.setDimensionColors(vs.getDimensionColors(name));
               context.setSharedPalette(vs.getSharedPalette(name));
            });
      }

      return scope;
   }

   /**
    * Apply brush.
    */
   protected void applyBrushing() {
      // not brushing target?
      if(adata == null) {
         // brushing source?
         if(isBrushingSource()) {
            voComparator = new BrushingComparator();
            setColorFrame(applyBrushing(getColorFrame(null), odata));

            for(String measure : cvisitor.getMeasures()) {
               VisualFrame frame = cvisitor.getMeasureFrame(measure);
               frame = applyBrushing((ColorFrame) frame, odata);
               cvisitor.setMeasureFrame(measure, frame);
            }
         }

         acolor = null;
      }
      // brushing target?
      else {
         ColorFrame base = getColorFrame(null);
         ColorFrame dimFrame;

         if(companionBrushing && base != null) {
            dimFrame = new CompanionBrushColorFrame(null, false, base, vizContext.dark);
         }
         else {
            StaticColorFrame flat = new StaticColorFrame();
            flat.setUserColor(brushDimColor);
            dimFrame = flat;
         }

         acolor = applyBrushing(getColorFrame(null), dimFrame);

         ColorFrame brushed = createBrushingTargetColorFrame(false, base);
         setColorFrame(applyBrushing(getColorFrame(null), brushed));

         for(String measure : cvisitor.getMeasures()) {
            VisualFrame frame = cvisitor.getMeasureFrame(measure);
            frame = applyBrushing((ColorFrame) frame, brushed);
            cvisitor.setMeasureFrame(measure, frame);
         }
      }
   }

   private ColorFrame createBrushingTargetColorFrame(boolean isAll, ColorFrame base) {
      // if showing all data, dim all. (53441)
      boolean dimAll = data instanceof BrushDataSet &&
         ((BrushDataSet) data).isBrushedDataEmpty() &&
         ((BrushDataSet) data).isBrushedDataOnly() || isAll;

      if(companionBrushing && base != null) {
         return new CompanionBrushColorFrame(null, !dimAll, base, vizContext.dark);
      }

      StaticColorFrame frame2 = new StaticColorFrame();
      frame2.setUserColor(dimAll ? brushDimColor : brushHLColor);
      return frame2;
   }

   /**
    * Constructor.
    * @param info the specified chart info.
    * @param desc the specified chart descriptor.
    * @param adata the data generated without brushing, null if no brushing.
    * @param data the data generated with brushing.
    * @param vars the specified variable table.
    * @param vsrc the source (worksheet/tbl, query) of the chart.
    */
   protected GraphGenerator(ChartInfo info, ChartDescriptor desc, DataSet adata, DataSet data,
                            VariableTable vars, String vsrc, int sourceType, Dimension size)
   {
      super();

      this.vizContext = VizContext.LEGACY;
      this.chartFormat = null;
      this.chartPadding = null;
      this.companionBrushing = resolveCompanionBrushing(vizContext);
      this.graphSize = size;
      adata = getFixedDataSet(info, adata, true);
      data = getFixedDataSet(info, data, false);
      this.origInfo = info;
      this.info = getFixedInfo(info, data);
      this.desc = desc;
      this.desc0 = desc;
      // check for discrete measures and if found, wrap dataset with an
      // aliased dataset
      adata = getDiscreteMeasureDataSet(adata, this.info);
      data = getDiscreteMeasureDataSet(data, this.info);
      this.adata = getDataSet(adata);
      this.odata = getDataSet(data);
      this.data = getDataSet(data);
      this.vars = vars;
      this.graph = new EGraph();

      xdims = new ArrayList<>();
      xmeasures = new ArrayList<>();
      ydims = new ArrayList<>();
      ymeasures = new ArrayList<>();
      xdimlabels = new HashMap<>();
      ydimlabels = new HashMap<>();
      xmeasurelabels = new HashMap<>();
      ymeasurelabels = new HashMap<>();
      scales = new Hashtable<>();
      rotatedCoords = new HashSet<>();
      // fdata is used to initialize the visual frame
      DataSet fdata = adata == null ? odata : adata;
      // create color frame
      boolean sep = !info.isMultiAesthetic();
      cstrategy = new VSColorFrameStrategy(info, VizContext.LEGACY);
      cvisitor = new VSFrameVisitor(info, fdata, cstrategy, sep, data,
                                    null, vsrc, sourceType, getFrameInitializer());

      if(vars != null) {
         try {
            setQuerySandbox(vars.get("querySandbox"));
            vars.remove("querySandbox");
         }
         catch(Exception ex) {
         }
      }

      applyHighlight();

      // create shape frame
      shpstrategy = new VSShapeFrameStrategy(info);
      shpvisitor = new VSFrameVisitor(info, fdata, shpstrategy, sep, data,
                                      null, vsrc, sourceType, getFrameInitializer());
      // create texture frame
      tstrategy = new VSTextureFrameStrategy(info);
      tvisitor = new VSFrameVisitor(info, fdata, tstrategy, sep, data,
                                    null, vsrc, sourceType, getFrameInitializer());
      // create line frame
      lnstrategy = new VSLineFrameStrategy(info);
      lnvisitor = new VSFrameVisitor(info, fdata, lnstrategy, sep, data,
                                     null, vsrc, sourceType, getFrameInitializer());
      // create size frame
      szstrategy = new VSSizeFrameStrategy(info);
      szvisitor = new VSFrameVisitor(info, fdata, szstrategy, sep, null,
                                     null, vsrc, sourceType, getFrameInitializer());
      // create text frame
      txtstrategy = new VSTextFrameStrategy(info);
      txtvisitor = new VSFrameVisitor(info, fdata, txtstrategy, sep, null, null, vsrc, sourceType,
                                      getFrameInitializer());
   }

   /**
    * Get the axis descriptor of a scale.
    */
   protected AxisDescriptor getAxisDescriptor(Scale scale, String axisType) {
      String[] fields = scale.getFields();
      boolean mekko = info.getRTChartType() == CHART_MEKKO;

      for(int i = 0; i < fields.length; i++) {
         if((fields[i].startsWith("__") || getChartRef(fields[i], true, null) == null) && !mekko) {
            continue;
         }

         return getAxisDescriptor(ElementVO.getBaseName(fields[i]));
      }

      // throw new RuntimeException("Axis not found for scale: " + scale);
      // fake axis should not show label
      AxisDescriptor desc = new AxisDescriptor();
      desc.setLabelVisible(false);
      desc.getAxisLabelTextFormat().getCSSFormat().setCSSDictionary(null);
      desc.setLineColor(this.desc.getPlotDescriptor().getBorderColor());

      // copy the axis line setting from the inner dim of facet because the
      // axis of the fake axis overlaps the inner-most outer dim.
      // should not use y axis line color on x. (57725)
      if(!info.isInvertedGraph() && ydims.size() > 0 && "y".equals(axisType)) {
         AxisDescriptor desc2 = getAxisDescriptor(ydims.get(ydims.size() - 1));

         if(desc2 != null) {
            desc.setLineColor(desc2.getLineColor());
            desc.setLineVisible(desc2.isLineVisible());
            // a line the author hid is not a seeded-off one
            desc.setUserLineVisible(desc2.isUserLineVisible());
         }
      }

      return desc;
   }

   /**
    * Get the axis descriptor of a chart ref.
    */
   protected AxisDescriptor getAxisDescriptor0(ChartRef ref) {
      AxisDescriptor rdesc = null;

      if(ref instanceof VSChartRef) {
         rdesc = ((VSChartRef) ref).getRTAxisDescriptor();
      }

      return rdesc == null ? ref.getAxisDescriptor() : rdesc;
   }

   /**
    * Get the axis descriptor of a chart info.
    */
   protected AxisDescriptor getAxisDescriptor0() {
      AxisDescriptor rdesc = null;

      if(info instanceof VSChartInfo) {
         rdesc = ((VSChartInfo) info).getRTAxisDescriptor();
      }

      return rdesc == null ? info.getAxisDescriptor() : rdesc;
   }

   /**
    * Get the secondary axis descriptor of a chart info, preferring the runtime one exactly as
    * getAxisDescriptor0 does for the primary.
    */
   protected AxisDescriptor getAxisDescriptor2() {
      AxisDescriptor rdesc = null;

      if(info instanceof VSChartInfo) {
         rdesc = ((VSChartInfo) info).getRTAxisDescriptor2();
      }

      return rdesc == null ? info.getAxisDescriptor2() : rdesc;
   }

   /**
    * Check if is rotated.
    */
   protected boolean isRotated(Coordinate coord) {
      return rotatedCoords.contains(coord);
   }

   /**
    * Whether brushing recedes a mark to its own companion rather than to a flat colour. A
    * deployment that has themed either brushing colour keeps the flat pair: the two are tuned
    * together, and honouring one alone produces a combination nobody designed. Both constructors
    * resolve it the same way, so the rule lives here rather than in each of them.
    */
   private static boolean resolveCompanionBrushing(VizContext ctx) {
      return ctx.modern
         && !CSSDictionary.getDictionary().checkPresent(".brush-dim-color")
         && !CSSDictionary.getDictionary().checkPresent(".brush-highlight-color");
   }

   /**
    * Check if the chart is the brushing source.
    * @return true if the chart is the brushing source, false otherwise.
    */
   public boolean isBrushingSource() {
      return bconds != null && !bconds.isEmpty();
   }

   /**
    * Check if the chart is the brushing target.
    * @return true if the chart is the brushing target, false otherwise.
    */
   public boolean isBrusingTarget() {
      return adata != null;
   }

   /**
    * Check if the chart is zooming.
    * @return true if the chart is zooming, false otherwise.
    */
   public boolean isZooming() {
      return zconds != null && !zconds.isEmpty();
   }

   /**
    * Apply highlight.
    */
   protected void applyHighlight() {
      // don't apply highlight defined on node on edge. (56974)
      if(GraphTypes.isRelation(info.getChartType())) {
         return;
      }

      if(adata == null) {
         if(!isBrushingSource()) {
            setColorFrame(applyHighlight(getColorFrame(null), odata));

            for(String measure : cvisitor.getMeasures()) {
               VisualFrame frame = cvisitor.getMeasureFrame(measure);
               frame = applyHighlight((ColorFrame) frame, odata);
               cvisitor.setMeasureFrame(measure, frame);
            }
         }

         acolor = null;
      }
   }

   /**
    * Apply brushing.
    */
   protected ColorFrame applyBrushing(ColorFrame frame, ColorFrame frame2) {
      if(frame == null) {
         return frame2;
      }

      CompositeColorFrame cframe = new CompositeColorFrame();
      cframe.addFrame(frame2);
      cframe.addFrame(frame);

      return cframe;
   }

   /**
    * Apply brushing.
    */
   protected ColorFrame applyBrushing(ColorFrame color, DataSet data) {
      HLColorFrame hframe = getHLColorFrame(brushHLColor);
      hframe.setDefaultColor(brushDimColor);

      if(color == null) {
         return hframe;
      }

      CompositeColorFrame cframe = new CompositeColorFrame();

      if(companionBrushing) {
         cframe.addFrame(new CompanionBrushColorFrame(hframe, false, color, vizContext.dark));
      }
      else {
         cframe.addFrame(hframe);
      }

      cframe.addFrame(color);
      return cframe;
   }

   /**
    * Get highlight color frame.
    */
   protected HLColorFrame getHLColorFrame(Color color) {
      HighlightGroup group = new HighlightGroup();
      TextHighlight highlight = new TextHighlight();
      ConditionList bconds = this.bconds.clone();
      String col = null;

      if(GraphTypes.isBoxplot(info.getChartType())) {
         for(int i = 0; i < bconds.getConditionSize(); i += 2) {
            ConditionItem item = bconds.getConditionItem(i);

            if(item.getXCondition().getOperation() == XCondition.BETWEEN) {
               DataRef ref = item.getAttribute();
               String attr = ref.getAttribute().trim();

               // between condition is for outlier point
               if(attr.startsWith(BoxDataSet.OUTLIER_PREFIX) &&
                  attr.length() > BoxDataSet.OUTLIER_PREFIX.length())
               {
                  item.setAttribute(new ColumnRef(new AttributeRef(
                     attr.substring(BoxDataSet.OUTLIER_PREFIX.length()))));
               }
               // between condition is for boxplot ranges (min-q25-medium-q45-max)
               else {
                  item.setAttribute(new ColumnRef(new AttributeRef(BoxDataSet.MAX_PREFIX + attr)));
               }
            }
         }
      }
      // tree only highlight the node at the level where brushing condition is applied (46589).
      else if(GraphTypes.isRelation(info.getChartType())) {
         RelationChartInfo info2 = (RelationChartInfo) info;
         String src = info2.getRTSourceField().getFullName();
         String target = info2.getRTTargetField().getFullName();
         Set<String> cols = new HashSet<>();

         for(int i = 0; i < bconds.getConditionSize(); i += 2) {
            ConditionItem item = bconds.getConditionItem(i);
            DataRef ref = item.getAttribute();
            String col2 = null;

            if(ref instanceof ColumnRef) {
               col2 = ((ColumnRef) ref).getCaption();
            }

            col2 = col2 == null ? ref.getName() : col2;

            if(Tool.equals(col2, src) || Tool.equals(col2, target)) {
               cols.add(col2);
            }
         }

         // only apply highlight on selected level if only one of source/target is selected.
         if(cols.size() == 1) {
            col = cols.iterator().next();
         }
      }

      highlight.setForeground(color);
      highlight.setConditionGroup(bconds);
      group.addHighlight("_brush_", highlight);
      highlight.setName("_brush_");
      HLColorFrame hframe = new HLColorFrame(col, group, data, true);
      hframe.setQuerySandbox(querySandbox);

      return hframe;
   }

   /**
    * Getter of asset query sandbox.
    */
   public Object getQuerySandbox() {
      return this.querySandbox;
   }

   /**
    * Setter of asset query sandbox.
    */
   public void setQuerySandbox(Object querySandbox) {
      this.querySandbox = querySandbox;
   }

   /**
    * Replace highlight variables.
    */
   protected void replaceHLVariables(HighlightGroup group, VariableTable vars) {
      group.replaceVariables(vars);

      String[] levels = group.getLevels();

      for(int i = 0; i < levels.length; i++) {
         String[] names = group.getNames(levels[i]);

         for(int j = 0; j < names.length; j++) {
            Highlight highlight = group.getHighlight(levels[i], names[j]);
            highlight.replaceVariables(vars);
         }
      }
   }

   /**
    * Apply highlight.
    */
   protected ColorFrame applyHighlight(ColorFrame color, DataSet data) {
      HighlightRef[] arr = getHighlightRefs();
      List<ColorFrame> list = new ArrayList<>();
      boolean wordCloud = GraphTypeUtil.isWordCloud(info, true);

      for(int i = 0; i < arr.length; i++) {
         applyHighlight(data, arr[i], list);
      }

      if(info instanceof MergedChartInfo || list.isEmpty() && arr.length == 0) {
         HighlightGroup group = info.getHighlightGroup();
         String name = wordCloud ? "value" : null;
         createHLColorFrame(data, list, name, group);
      }

      // contour doesn't support highlight
      if(list.size() > 0 && !GraphTypes.isContour(info.getChartType())) {
         CompositeColorFrame cframe = new CompositeColorFrame();

         // highlight first
         for(int i = 0; i < list.size(); i++) {
            cframe.addFrame(list.get(i));
         }

         if(color != null) {
            cframe.addFrame(color);
         }

         if(cframe.getFrameCount() == 1) {
            color = (ColorFrame) cframe.getFrame(0);
         }
         else {
            color = cframe;
         }
      }

      return color;
   }

   // apply highlight defined in a measure.
   private void applyHighlight(DataSet data, HighlightRef ref, List<ColorFrame> list) {
      HighlightGroup group = replaceHLVariables(ref.getHighlightGroup());
      String name = GraphTypeUtil.isWordCloud(info) ? "value" : ((ChartRef) ref).getFullName();
      createHLColorFrame(data, list, name, group);
   }

   // create a highlight colorframe and add to list.
   private void createHLColorFrame(DataSet data, List<ColorFrame> list, String name,
                                   HighlightGroup group)
   {
      HLColorFrame frame = new HLColorFrame(name, group, data);
      frame.setQuerySandbox(querySandbox);

      if(!frame.isEmpty()) {
         list.add(frame);
      }
   }

   private HighlightGroup replaceHLVariables(HighlightGroup group) {
      if(group != null) {
         group = group.clone();
         replaceHLVariables(group, vars);
      }

      return group;
   }

   private HighlightGroup getTextHighlightGroup(DataRef ref, ChartBindable info) {
      // tree text field is apply on target and not source.
      boolean ignoreTextField = info instanceof RelationChartInfo &&
         Objects.equals(ref, ((RelationChartInfo) info).getSourceField());
      AestheticRef textField = info != null && !ignoreTextField ? info.getTextField() : null;
      HighlightGroup highlight = null;

      if(textField != null && textField.getDataRef() instanceof HighlightRef) {
         highlight = GraphUtil.getTextHighlightGroup(
            (HighlightRef) textField.getDataRef(),
            info instanceof ChartInfo ? (ChartInfo) info : null);
      }
      else if(ref instanceof HighlightRef) {
         highlight = ((HighlightRef) ref).getTextHighlightGroup();
      }
      else if(info instanceof ChartInfo) {
         highlight = ((ChartInfo) info).getTextHighlightGroup();
      }

      if(highlight != null) {
         highlight.setQuerySandbox(getQuerySandbox());
      }

      return replaceHLVariables(highlight);
   }

   /**
    * Create element graph.
    */
   public EGraph createEGraph() {
      try(CategoricalColorFrameContext.Scope scope = bindColorContext()) {
         fixComparer();
         fixDefaultFormats();
         topDownApplied = false;
         createEGraph0();
         fixGraphProperties();
         dropSeriesFillOverFills();

         if(topDownApplied) {
            for(int i = 0; i < graph.getElementCount(); i++) {
               if(graph.getElement(i) instanceof IntervalElement) {
                  ((IntervalElement) graph.getElement(i)).setDodgeReversed(true);
               }
            }
         }

         if(dateComparison != null) {
            GraphDefault.setDefaultOutlines(graph);
            DateComparisonUtil.applyDateRange(dateComparison, graph, (VSChartInfo) info, data);
         }

         return graph;
      }
   }

   // a marked line or line radar draws a translucent fill under each series
   private static void setSeriesFill(LineElement line) {
      line.setSeriesFillAlpha(SERIES_FILL_ALPHA);
      line.setSeriesFillMax(LegendEntryCount.CROWDED_ABOVE);
   }

   // a line sharing its plot with bars or areas would cover them
   private void dropSeriesFillOverFills() {
      boolean fills = false;

      for(int i = 0; i < graph.getElementCount(); i++) {
         GraphElement elem = graph.getElement(i);
         fills = fills || elem instanceof IntervalElement || elem instanceof AreaElement;
      }

      for(int i = 0; fills && i < graph.getElementCount(); i++) {
         if(graph.getElement(i) instanceof LineElement line) {
            line.setSeriesFillAlpha(0);
         }
      }
   }

   protected PolarCoord createPolarCoord(int type, Scale xscale) {
      PolarCoord coord;

      if(type == CHART_3D_PIE) {
         Rect25Coord inner = new Rect25Coord(null, xscale);
         coord = new PolarCoord(inner);
      }
      else {
         coord = new PolarCoord(xscale);
      }

      if(GraphTypeUtil.isPolar(info, true)) {
         coord.setPieRatio(desc.getPlotDescriptor().getPieRatio());
         coord.setPieCapRatio(vizContext.modern && GraphTypes.isPie(type) ? 0.8 : 0);
         coord.setClockwiseFromTop(vizContext.modern && GraphTypes.isPie(type) &&
                                   type != CHART_3D_PIE);
      }

      return coord;
   }

   // get the fake measure value if there is no measure.
   protected Integer getFakeVal(boolean xdcontained, boolean ydcontained) {
      boolean pie = GraphTypes.isPie(info.getRTChartType());
      boolean wordcloud = info.getTextField() != null;

      if(GraphTypeUtil.isDotPlot(info)) {
         return 0;
      }

      return (xdcontained || ydcontained || pie || wordcloud ||
         // using null when there is no dim binding would
         // cause the data points to be ignored
         !xdcontained && !ydcontained) ? 1 : null;
   }

   /**
    * Fix the egraph of the specified coord, set the attribute from desc and
    * info.
    */
   protected void fixGraphProperties() {
      LegendsDescriptor legends = desc.getLegendsDescriptor();
      TitlesDescriptor titlesDesc = desc.getTitlesDescriptor();
      PlotDescriptor plotdesc = desc.getPlotDescriptor();

      if(titlesDesc != null) {
         TitleDescriptor xtitle = titlesDesc.getXTitleDescriptor();
         TitleDescriptor ytitle = titlesDesc.getYTitleDescriptor();
         TitleDescriptor x2title = titlesDesc.getX2TitleDescriptor();
         TitleDescriptor y2title = titlesDesc.getY2TitleDescriptor();

         graph.setXTitleSpec(getTitleSpec(xtitle, "x", axisLabelsDrawn("x")));
         graph.setX2TitleSpec(getTitleSpec(x2title, "x2", axisLabelsDrawn("x2")));
         graph.setYTitleSpec(getTitleSpec(ytitle, "y", axisLabelsDrawn("y")));
         graph.setY2TitleSpec(getTitleSpec(y2title, "y2", axisLabelsDrawn("y2")));
         // a modern chart draws the y titles as a row above the plot; the layout falls back to
         // the rotated strip for a coordinate that is not rectangular
         graph.setYTitleLane(vizContext.modern);
         graph.setYTitleLaneGap(vizContext.modern ? VSChartChromeDefaults.titleLaneGap(vizContext) : 0);
      }

      // setup visual frames, need to do before element options since GraphDefault.isInPlot
      // checks existance of TextFrame
      for(int i = 0; i < graph.getElementCount(); i++) {
         GraphElement elem = graph.getElement(i);

         // the Gantt arrows take no legend, no values, no text format and no chart alpha
         if(elem instanceof LinkElement) {
            continue;
         }

         String var = elem.getVarCount() == 0 ? null : elem.getVar(0);
         boolean interval = var != null && var.contains(IntervalDataSet.TOP_PREFIX);
         var = GraphUtil.getOriginalCol(var);

         ChartRef aggr = getChartRef(var);
         ColorFrame color = elem.getColorFrame();
         SizeFrame size = elem.getSizeFrame();
         VisualFrame shpframe = null;

         if(elem.getTextureFrame() != null) {
            shpframe = elem.getTextureFrame();
         }
         else if(elem.getLineFrame() != null) {
            shpframe = elem.getLineFrame();
         }
         else if(elem.getShapeFrame() != null) {
            shpframe = elem.getShapeFrame();
         }

         for(VisualFrame frame : LegendGroup.getLegendFrames(color)) {
            processColorLegend(legends, elem, frame);
         }

         for(VisualFrame frame : LegendGroup.getLegendFrames(shpframe)) {
            processShapeLegend(legends, var, frame);
         }

         for(VisualFrame frame : LegendGroup.getLegendFrames(size)) {
            processSizeLegend(legends, var, frame, interval);
         }

         boolean forceText = info.getChartType() == CHART_TREE &&
            elem.getTextFrame() == null;
         boolean valuesVisible = plotdesc.isValuesVisible() || forceText;

         // don't show duplicate values.
         if(valuesVisible && info instanceof RelationChartInfo && info.getTextField() != null &&
            ((RelationChartInfo) info).getRTTargetField() != null &&
            info.getRTTextField() instanceof VSDataRef &&
            Tool.equals(((RelationChartInfo) info).getRTTargetField().getFullName(),
               ((VSDataRef) info.getRTTextField()).getFullName()))
         {
            valuesVisible = false;
         }

         // text should be shown for relation chart even with brushing. (56992)
         boolean textOnBrush = valuesVisible && GraphTypes.isRelation(info.getChartType());

         if(valuesVisible && supportShowValue() &&
            !(elem instanceof TreemapElement) &&
            (elem.getHint("overlaid") == null || textOnBrush) &&
            elem.getHint("_sparkline_point_") == null &&
            !"true".equals(elem.getHint("_pareto_")) &&
            elem.getHint("_show_point_") == null)
         {
            TextFrame text2;

            if(plotdesc.isStackValue() && elem instanceof StackableElement &&
               elem.isStack() && ((StackableElement) elem).isStackGroup())
            {
               String[] measures = GraphTypeUtil.isStackMeasures(info, desc) ? elem.getVars()
                  : new String[] { elem.getVar(0) };
               text2 = new StackTextFrame(elem, measures);
            }
            else if(elem instanceof SchemaElement &&
               ((SchemaElement) elem).getPainter() instanceof BoxPainter)
            {
               CompositeTextFormat valueFormat =
                  GraphFormatUtil.getTextFormat(info, aggr, plotdesc, false);
               Format format = GraphUtil.getFormat(valueFormat);
               Format defaultFormat = getDefaultFormat(elem);
               boolean userDefined = valueFormat == null ?
                  false : !valueFormat.getUserDefinedFormat().getFormat().isEmpty();
               text2 = new MultiTextFrame(elem.getVars());
               ((MultiTextFrame) text2).setValueFormat(userDefined ? format : defaultFormat);
            }
            else {
               text2 = new DefaultTextFrame();
            }

            TextFrame text1 = elem.getTextFrame();

            if(text1 != null) {
               TextFrame text0;
               CompositeTextFormat textFmt = info.isMultiStyles()
                  ? GraphFormatUtil.getTextFormat((ChartBindable) aggr, aggr, plotdesc)
                  : GraphFormatUtil.getTextFormat(info, aggr, plotdesc);
               Format textDefFmt = getDefaultFormat(text1);
               Format textFormat = getTextFormat(getTextFiled(aggr));

               // if there is a default format from the data, use it instead of the one
               // in aggr, which may just be the AUTO_FORMAT. (61631)
               if(textDefFmt != null) {
                  textFmt = textFmt.clone();
                  textFmt.getDefaultFormat().setFormat(null);
               }

               Format text1Format = GraphUtil.getFormat(textFmt);

               if(text1Format == null) {
                  text1Format = textDefFmt;
               }

               if(aggr == null) {
                  text0 = new ValueTextFrame(text1, text2, text1Format,
                                         GraphUtil.getFormat(plotdesc.getTextFormat()));
               }
               else {
                  CompositeTextFormat valueFormat = aggr.getTextFormat();

                  if(GraphUtil.getFormat(valueFormat) == null) {
                     AxisDescriptor axisDesc = getAxisDescriptor0(aggr);
                     valueFormat = getAxisLabelFormat(axisDesc, new String[]{ aggr.getFullName() },
                                                      false);
                  }

                  if(text1 instanceof MultiTextFrame) {
                     ((MultiTextFrame) text1).setValueFormat(text1Format);
                  }

                  text0 = new ValueTextFrame(text1, text2, text1Format,
                                         GraphUtil.getFormat(valueFormat));
               }

               text0.setField(text1.getField());
               elem.setTextFrame(text0);
               // text already formatted in TextFrame2
               elem.getTextSpec().setFormat(null);
            }
            else {
               elem.setTextFrame(text2);
            }
         }

         fixTextFrame(plotdesc, elem, aggr);
      }

      for(int i = 0; i < graph.getElementCount(); i++) {
         GraphElement elem = graph.getElement(i);

         if(elem instanceof LinkElement) {
            continue;
         }

         // if stack-measure, the last measure is used for setting formats (48341).
         String var = elem.getVarCount() == 0 ? null : elem.getVar(elem.getVarCount() - 1);

         if(elem instanceof RelationElement) {
            var = ((RelationElement) elem).getSourceDim();
         }

         ChartRef cref = info.getFieldByName(GraphUtil.getOriginalCol(var), true);
         CompositeTextFormat format = info.isMultiAesthetic() && cref instanceof ChartBindable
            ? GraphFormatUtil.getTextFormat((ChartBindable) cref, cref, plotdesc)
            : GraphFormatUtil.getTextFormat(info, cref, plotdesc);
         Format fmt = getDefaultFormat(elem);

         if(elem.getTextFrame() != null) {
            TextFrame text = elem.getTextFrame();
            Format fmt2 = getDefaultFormat(text);

            if(fmt2 != null) {
               fmt = fmt2;
            }
         }

         if(elem instanceof TreemapElement) {
            TreemapElement.Type mapType = ((TreemapElement) elem).getMapType();

            for(String tdim : ((TreemapElement) elem).getTreeDims()) {
               ChartRef ref = info.getFieldByName(tdim, false);
               CompositeTextFormat fmt2 = GraphFormatUtil.getTextFormat(info, ref, plotdesc);
               HighlightGroup highlight = getTextHighlightGroup(ref, info);
               TextSpec textSpec = GraphUtil.getTextSpec(fmt2, fmt, highlight);
               Format textFmt = textSpec.getFormat();
               elem.setTextSpec(tdim, textSpec);

               if(elem.getTextFrame() instanceof CurrentTextFrame) {
                  CurrentTextFrame textFrame = (CurrentTextFrame) elem.getTextFrame();
                  textFrame.setIncludeParents(plotdesc.isIncludeParentLabels() &&
                     // parent labels are displayed in its own area and shouldn't be on child
                     mapType != TreemapElement.Type.SUNBURST &&
                     mapType != TreemapElement.Type.ICICLE);

                  if(textFmt != null) {
                     textFrame.setFormat(tdim, textFmt);
                  }
               }

               if(isTextColorSet(fmt2, textSpec) || highlight != null) {
                  elem.setAutoTextColor(false);
               }
            }
         }
         else if(elem instanceof RelationElement) {
            initRelationElement(plotdesc, (RelationElement) elem);
         }
         else if(GraphTypes.isRadar(info.getChartType())) {
            for(int k = 0; k < elem.getDimCount(); k++) {
               String dim = elem.getDim(k);
               ChartRef ref = info.getFieldByName(dim, false);
               HighlightGroup highlight = getTextHighlightGroup(ref, info);
               CompositeTextFormat fmt2 = GraphFormatUtil.getTextFormat(info, ref, plotdesc);
               elem.setTextSpec(dim, GraphUtil.getTextSpec(fmt2, fmt, highlight));
            }
         }

         HighlightGroup highlight = null;

         if(GraphTypeUtil.isWordCloud(info) || elem instanceof TreemapElement ||
            elem instanceof RelationElement)
         {
            HighlightRef[] hrefs = getHighlightRefs();

            for(HighlightRef href : hrefs) {
               highlight = getTextHighlightGroup(href, info);

               if(highlight != null) {
                  String fullname = ((VSDataRef) href).getFullName();
                  TextSpec ospec = elem.getTextSpec(fullname);
                  CompositeTextFormat format2 =
                     GraphFormatUtil.getTextFormat(info, (ChartRef) href, plotdesc);
                  Format fmt2 = ospec != null ? ospec.getFormat() : fmt;
                  elem.setTextSpec(fullname, GraphUtil.getTextSpec(format2, fmt2, highlight));

                  // mname for wordcloud is 'value'
                  if(GraphTypeUtil.isWordCloud(info)) {
                     elem.setTextSpec("value", elem.getTextSpec(fullname));
                  }
               }
            }
         }

         AestheticRef textField = getTextFiled(cref);

         if(textField != null) {
            // if bind text field, don't use the default format for aggregate, should
            // use the default format for the text field. (49405)
            fmt = getDefaultFormat(textField.getFullName());

            if(highlight == null && textField.getDataRef() instanceof HighlightRef) {
               highlight = ((HighlightRef) textField.getDataRef()).getTextHighlightGroup();
            }
         }

         elem.setHint(GraphElement.HINT_EXPLODED, plotdesc.isExploded() + "");
         elem.setTextSpec(GraphUtil.getTextSpec(format, fmt, highlight));

         // if element wide format exists, let it be inherited by dimension. (53466, 54022)
         if(elem.getTextSpec().getFormat() != null && !(elem instanceof RelationElement)) {
            for(String dim : elem.getTextSpecDims()) {
               TextSpec spec = elem.getTextSpec(dim);

               if(spec.getFormat() == null) {
                  spec.setFormat(elem.getTextSpec().getFormat());
               }
            }
         }

         // already formatted in TextFrame2
         if(elem.getTextFrame() instanceof ValueTextFrame) {
            elem.getTextSpec().setFormat(null);
         }

         if(isValueInsideMark(elem)) {
            elem.setLabelPlacement(GraphConstants.CENTER);
            elem.setValueFitInside(true);
            elem.setAutoTextColor(!isTextColorSet(format, elem.getTextSpec()));
         }

         if(format.getUserDefinedFormat().isColorDefined()) {
            elem.setAutoTextColor(false);
         }

         applyAlpha(plotdesc, elem);

         // don't rescale sparkline so sparklines and text totals can
         // lineup better regardless of the sizes.
         // gantt chart in-plot option is disabled and should be false.
         elem.setInPlot(GraphDefault.isInPlot(plotdesc, elem, graph) &&
                           // dotplot stacks points on a y axis with a fake (1) value. (60197)
                           (!isSparkline() || fake) &&
                           !GraphTypes.isGantt(info.getChartType()));

         // don't support shine for sparkline bar, it's too small
         if(desc.isApplyEffect() && !isSparkline() && elem.getHint("_show_point_") == null) {
            elem.setHint(GraphElement.HINT_SHINE, "true");
         }

         if(isSparkline()) {
            elem.setHint(GraphElement.HINT_MAX_WIDTH, 60);
            elem.setHint(GraphElement.HINT_MAX_HEIGHT, 20);
         }
      }

      // vector plots draw the grid and zero lines on whole pixels
      graph.setGridLineSnap(vizContext.modern);

      if(legends != null) {
         Dimension2D psize = legends.getPreferredSize();
         legends.setPreferredSize(psize);
         GraphUtil.setLegendOptions(graph, legends);
         int layout = graph.getLegendLayout();
         boolean row = layout == GraphConstants.TOP || layout == GraphConstants.BOTTOM;

         if(vizContext.modern && psize == null) {
            if(layout == GraphConstants.LEFT || layout == GraphConstants.RIGHT) {
               graph.setLegendMaxRatio(0.3);
            }
            else if(row) {
               graph.setLegendMaxRatio(0.25);
            }
         }

         // a top or bottom row, or a left or right column, aligns
         boolean column = layout == GraphConstants.LEFT || layout == GraphConstants.RIGHT;
         graph.setLegendAlignment(row || column ? legends.getAlignment() : 0);
         graph.setLegendInMarkOrder(vizContext.modern);
         // a modern top or bottom row sets its entries at their own width, the density's gap apart
         graph.setLegendItemGap(vizContext.modern ?
                                   VSChartChromeDefaults.legendItemGap(vizContext) : 0);
         graph.setLegendDistinctLabels(vizContext.modern);
         graph.setLegendCrispBand(vizContext.modern);
         graph.setLegendEllipsis(vizContext.modern);
         graph.setLegendMilestoneShape(vizContext.modern);
         // the extra paddings and GAPs are modern's; a classic or report chart keeps main's layout
         graph.setLegendModernSpacing(vizContext.modern);
         // a filled radar, points and a Gantt (whose milestone legend entry sits on the
         // translucent point element) key their translucent marks with solid symbols
         graph.setLegendOpaque(vizContext.modern &&
                                  (info.getRTChartType() == CHART_FILL_RADAR ||
                                   GraphTypeUtil.isChartType(info, GraphTypes::isPoint) ||
                                   GraphTypeUtil.isChartType(info, GraphTypes::isGantt)));
      }

      // for separator chart, we must use measure to get chart type
      List<String> measures = ymeasures.size() > 0 ?  ymeasures : xmeasures;
      boolean isWaterfall = false;

      if(measures.size() > 0) {
         String measure = measures.get(0);
         isWaterfall = GraphTypes.isWaterfall(GraphTypeUtil.getChartType(measure, info));

         if(!GraphTypes.isRadar(GraphTypeUtil.getChartType(measure, info)) &&
            !GraphTypes.isPie(GraphTypeUtil.getChartType(measure, info)) &&
            !GraphTypes.isFunnel(GraphTypeUtil.getChartType(measure, info)) &&
            !GraphTypes.isContour(GraphTypeUtil.getChartType(measure, info)) &&
            desc.getTargetCount() > 0)
         {
            // Add graph targets
            for(int i = 0; i < desc.getTargetCount(); i++) {
               GraphTarget target = desc.getTarget(i);
               /**
                * In case of multiple chart types, need to get individual
                * chart type for the field of each target.  Otherwise the
                * incorrect chart type could get to the form and the wrong
                * data might be extracted from the dataset.
                */
               int chartType = GraphTypeUtil.getChartType(target.getField(), info);
               addTarget(target, chartType, i, plotdesc);
            }
         }
      }
      // a Gantt has no measure shelf, its targets are on the time axis
      else if(getTimeTargetField() != null) {
         for(int i = 0; i < desc.getTargetCount(); i++) {
            addTarget(desc.getTarget(i), info.getChartType(), i, plotdesc);
         }
      }

      if(!isWaterfall && !GraphTypeUtil.isMap(info) && !GraphTypes.isBoxplot(info.getChartType()) &&
         !GraphTypes.isFunnel(info.getChartType()) && !fake)
      {
         // the inPlot property should set for trend line
         addTrendLine(plotdesc);
      }

      if(!GraphTypeUtil.isPolar(info, false) && !GraphTypeUtil.isMap(info)) {
         addGridLines(plotdesc);
      }

      addDensityContour();
      addPlotBanding(plotdesc);
      addPlotBackgroundColor(plotdesc);
   }

   protected void fixTextFrame(PlotDescriptor plotdesc, GraphElement elem, ChartRef aggr) {
      if(elem.getTextFrame() != null) {
         TextFrame text = elem.getTextFrame();

         if(!(text instanceof ValueTextFrame) || hasStackedMeasures(elem)) {
            Format tfmt = getDefaultFormat(text);
            ChartBindable bindable = info.isMultiAesthetic() && aggr instanceof ChartAggregateRef
               ? (ChartBindable) aggr : info;
            CompositeTextFormat dformat = GraphFormatUtil.getTextFormat(bindable, aggr, plotdesc);
            fixTextFieldDefaultFormat(bindable, tfmt, dformat);
            ChartRef highlightAggr = aggr;

            // stack measure highlight defined on the top (last) measure. (61282)
            if(hasStackedMeasures(elem)) {
               highlightAggr = info.getFieldByName(elem.getVar(elem.getVarCount() - 1), true);

               if(bindable == aggr && highlightAggr instanceof ChartBindable) {
                  bindable = (ChartBindable) highlightAggr;
               }
            }

            HighlightGroup highlight = getTextHighlightGroup(highlightAggr, bindable);
            text.getLegendSpec().setTextSpec(GraphUtil.getTextSpec(dformat, tfmt, highlight));

            if(text instanceof MultiTextFrame) {
               MultiTextFrame multiTextFrame = (MultiTextFrame) text;
               Format format = GraphUtil.getFormat(dformat);

               if(format == null) {
                  format = tfmt;
               }

               multiTextFrame.setValueFormat(format);
            }

            // different measure could be set different format. (53292)
            for(int k = 0; k < elem.getVarCount(); k++) {
               String var2 = elem.getVar(k);
               // total label uses the same format as regular value.
               String var3 = GraphTypes.isWaterfall(info.getRTChartType())
                  ? Tool.replace(var2, SumDataSet.SUM_HEADER_PREFIX, "") :
                  GraphTypes.isBoxplot(info.getRTChartType()) ? BoxDataSet.getBaseName(var2) : var2;

               ChartRef aggr2 = getChartRef(var3);
               ChartBindable bindable2 = info.isMultiAesthetic() && aggr2 instanceof ChartAggregateRef
                  ? (ChartBindable) aggr2 : info;
               CompositeTextFormat format = info.isMultiAesthetic()
                  ? GraphFormatUtil.getTextFormat((ChartBindable) aggr2, aggr2, plotdesc)
                  : GraphFormatUtil.getTextFormat(info, aggr2, plotdesc);
               var3 = BoxDataSet.getBaseName(var3);
               ChartRef highlightRef = info.getFieldByName(GraphUtil.getOriginalCol(var3), true);
               highlight = getTextHighlightGroup(highlightRef, bindable2);
               elem.setTextSpec(var2, GraphUtil.getTextSpec(format, tfmt, highlight));
            }
         }
      }
   }

   // a marked funnel or waterfall without a Text field centres its values inside the marks
   private boolean isValueInsideMark(GraphElement elem) {
      if(!vizContext.modern || info.getTextField() != null || !(elem instanceof IntervalElement)) {
         return false;
      }

      return ((IntervalElement) elem).isWaterfall() ||
         GraphTypes.isFunnel(info.getRTChartType()) &&
            (elem.getCollisionModifier() & GraphElement.MOVE_MIDDLE) != 0;
   }

   // modern: an author or stylesheet colour turns the automatic one off; classic: any non-default
   private boolean isTextColorSet(CompositeTextFormat fmt, TextSpec spec) {
      if(vizContext.modern) {
         return fmt != null && (fmt.getUserDefinedFormat().isColorDefined() ||
            !VSUtil.isIgnoreCSSFormat() && fmt.getCSSFormat().isColorDefined());
      }

      return !GDefaults.DEFAULT_TEXT_COLOR.equals(spec.getColor());
   }

   private static final double BOX_TINT_ALPHA = 0.15;
   private static final double SERIES_FILL_ALPHA = 0.06;

   private void initRelationElement(PlotDescriptor plotdesc, RelationElement elem) {
      // set source format
      String sdim = elem.getSourceDim();
      Format fmt = getDefaultFormat(sdim);
      ChartRef sourceRef = info.getFieldByName(sdim, false);
      CompositeTextFormat fmt2 = GraphFormatUtil.getTextFormat(info, sourceRef, plotdesc, false);
      CompositeTextFormat sourceFmt = fmt2;
      // relation highlights defined on source/target instead of textfield.
      HighlightGroup highlight = getTextHighlightGroup(sourceRef, null);
      TextSpec textSpec = GraphUtil.getTextSpec(fmt2, fmt, highlight);
      TextSpec sourceSpec = textSpec;
      setNodeTextBackground(plotdesc, textSpec, elem);
      elem.setTextSpec(sdim, textSpec);
      boolean applyAestheticsToSource = plotdesc.isApplyAestheticsToSource() &&
         (info.getColorField() == null || info.getColorField().getRTDataRef() == null);
      elem.setApplyAestheticsToSource(applyAestheticsToSource);

      if(info.getChartType() == CHART_TREE) {
         elem.setNodeCornerRadius(plotdesc.getNodeCornerRadius());
         String layout = plotdesc.getTreeLayout();
         // AUTO is resolved by the element's layout (only under plotFit); otherwise vertical
         boolean auto = PlotDescriptor.TREE_LAYOUT_AUTO.equals(layout);
         boolean horizontal = PlotDescriptor.TREE_LAYOUT_LEFT_RIGHT.equals(layout) ||
            PlotDescriptor.TREE_LAYOUT_RIGHT_LEFT.equals(layout);
         boolean flipped = PlotDescriptor.TREE_LAYOUT_BOTTOM_TOP.equals(layout) ||
            PlotDescriptor.TREE_LAYOUT_RIGHT_LEFT.equals(layout);
         elem.setTreeLayoutAuto(auto);
         elem.setHorizontal(horizontal);
         elem.setFlipped(flipped);
      }

      // set target format
      String tdim = elem.getTargetDim();
      ChartRef targetRef = info.getFieldByName(tdim, false);
      Format targetDefaultFmt = getDefaultFormat(tdim);
      fmt2 = GraphFormatUtil.getTextFormat(info, targetRef, plotdesc);
      Format fmt3 = null;

      // don't use dim default format if text field is bound. (51618)
      if(info.getRTTextField() == null) {
         fmt3 = targetDefaultFmt;
      }
      // if fmt is set for target (from text field), use it instead of null. (56953)
      else if(elem.getTextFrame() != null) {
         fmt3 = elem.getTextFrame().getLegendSpec().getTextSpec().getFormat();
      }

      HighlightGroup highlight2 = getTextHighlightGroup(targetRef, info);
      textSpec = GraphUtil.getTextSpec(fmt2, fmt3, highlight2);
      setNodeTextBackground(plotdesc, textSpec, elem);
      elem.setTextSpec(tdim, textSpec);

      // make sure defualt format for target is applied. (56986)
      if(elem.getTextFrame() instanceof ValueTextFrame) {
         Format targetFormat = GraphUtil.getFormat(targetRef.getTextFormat());

         if(targetFormat == null) {
            targetFormat = targetDefaultFmt;
         }

         // if text binding exist, show value use text binding format.
         if(info.getRTTextField() == null && targetDefaultFmt != null) {
            ((ValueTextFrame) elem.getTextFrame()).setValueFormat(targetDefaultFmt);
         }
         // otherwise use target dim format. (61268, 61294)
         else if(targetFormat != null) {
            ((ValueTextFrame) elem.getTextFrame()).setValueFormat(targetFormat);
         }
      }

      RelationChartInfo rinfo = (RelationChartInfo) info;
      ColorFrame colorFrame = null;

      if(rinfo.getNodeColorField() != null) {
         AestheticRef tref = rinfo.getNodeColorField();
         DataRef innerRef = tref.getDataRef();
         String columnName = rinfo.getNodeColorField().getFullName();

         if(vs != null) {
            final CategoricalColorFrameContext context = CategoricalColorFrameContext.getContext();
            context.setDimensionColors(vs.getDimensionColors(columnName));
            context.setSharedPalette(vs.getSharedPalette(columnName));
         }

         colorFrame = (ColorFrame) rinfo.getNodeColorField().getVisualFrame().clone();
         colorFrame = (ColorFrame) DivergingRamps.substitute(
            colorFrame, rinfo.getNodeColorField().getVisualFrameWrapper(), vizContext,
            cstrategy.isDarkRamp());
         colorFrame.setField(rinfo.getNodeColorField().getFullName());

         // the plot data may hold brushed rows only, so decide the sign on all data
         if(adata != null && colorFrame instanceof AutoDivergingColorFrame) {
            ((AutoDivergingColorFrame) colorFrame).setSignData(cvisitor.getData());
         }

         colorFrame.getLegendSpec().setTitle(GraphUtil.getCaption(rinfo.getRTNodeColorField()));

         VSFrameVisitor.setLegendComparator(tref, colorFrame, data);

         if(XSchema.isDateType(tref.getDataType())) {
            int dlevel = ((XDimensionRef) tref.getDataRef()).getDateLevel();
            Format dfmt = XUtil.getDefaultDateFormat(dlevel, tref.getDataType());
            TextSpec spec = colorFrame.getLegendSpec().getTextSpec();

            if(spec == null) {
               colorFrame.getLegendSpec().setTextSpec(spec);
            }

            colorFrame.getLegendSpec().getTextSpec().setFormat(dfmt);
         }

         if(colorFrame instanceof CategoricalColorFrame &&
            ((CategoricalColorFrame) colorFrame).isShareColors() && info instanceof VSChartInfo)
         {
            final CategoricalColorFrameContext context = CategoricalColorFrameContext.getContext();
            final VisualFrame sharedFrame = context.getSharedFrame(columnName, innerRef);

            if(sharedFrame != null) {
               colorFrame = (ColorFrame) sharedFrame.clone();
               colorFrame.setField(columnName);
               tref.setVisualFrame(colorFrame);
            }

            VSFrameVisitor.applySharedPalette(colorFrame);
            VSFrameVisitor.syncCategoricalFrame(colorFrame, data, innerRef, null, false);
            final VisualFrame saveFrame = (VisualFrame) colorFrame.clone();
            context.addSharedFrame(columnName, saveFrame, innerRef);
         }
         else {
            VSFrameVisitor.syncCategoricalFrame(colorFrame, data, innerRef, null, false);
         }
      }
      else {
         colorFrame = (ColorFrame) rinfo.getNodeColorFrameWrapper().getVisualFrame();
         colorFrame = colorFrame != null ? (ColorFrame) colorFrame.clone() : null;

         /* using color to fill node instead.
         // use white fill color for tree.
         if(info.getChartType() == CHART_TREE && elem.isLabelInside()) {
            elem.setFillColor(Color.WHITE);
         }
         */
      }

      boolean measureColor = colorFrame instanceof LinearColorFrame;
      colorFrame = applyHighlight(colorFrame, data);

      if(isBrushingSource()) {
         colorFrame = applyBrushing(colorFrame, data);
      }
      else if(isBrusingTarget()) {
         colorFrame = applyBrushing(
            colorFrame,
            createBrushingTargetColorFrame(elem.getHint("overlaid") != null, colorFrame));
      }

      elem.setNodeColorFrame(colorFrame);

      // marked tree boxes are a tint of their colour; a measure on colour and brushing stay solid
      if(vizContext.modern && info.getChartType() == CHART_TREE && !measureColor &&
         !isBrushingSource() && !isBrusingTarget())
      {
         elem.setBoxTint(BOX_TINT_ALPHA, VSObjectChromeDefaults.cardComposite(vizContext));

         if(highlight == null && highlight2 == null && !isTextColorSet(sourceFmt, sourceSpec) &&
            !isTextColorSet(fmt2, textSpec))
         {
            elem.setBoxInk(VSChartChromeDefaults.titleColor(vizContext));
         }
      }

      for(VisualFrame frame : LegendGroup.getLegendFrames(colorFrame)) {
         processColorLegend(desc.getLegendsDescriptor(), elem, frame);
      }

      if(rinfo.getNodeSizeField() != null) {
         AestheticRef tref = rinfo.getNodeSizeField();
         SizeFrame frame = (SizeFrame) tref.getVisualFrame().clone();

         VSFrameVisitor.setLegendComparator(tref, frame, data);
         elem.setNodeSizeFrame(frame);
         frame.setField(rinfo.getNodeSizeField().getFullName());
         frame.setScale(null);
         frame.getLegendSpec().setTitle(GraphUtil.getCaption(rinfo.getRTNodeSizeField()));

         // use all column for size. (57517, 57571)
         if(data instanceof BrushDataSet && !((BrushDataSet) data).isBrushedDataOnly() &&
            // discrete column doesn't have the ALL prefix. (58203)
            !frame.getField().startsWith(ChartAggregateRef.DISCRETE_PREFIX))
         {
            frame.setField(ElementVO.ALL_PREFIX + frame.getField());
         }
      }
      else {
         SizeFrame frame = (SizeFrame) rinfo.getNodeSizeFrameWrapper().getVisualFrame();
         frame = frame != null ? (SizeFrame) frame.clone() : null;
         elem.setNodeSizeFrame(frame);
      }

      String var = elem.getVarCount() == 0 ? null : elem.getVar(0);

      for(VisualFrame frame : LegendGroup.getLegendFrames(elem.getNodeSizeFrame())) {
         processSizeLegend(desc.getLegendsDescriptor(), var, frame, false);
      }

      // classic compares with the default colour; modern asks whether the author set one
      if(isTextColorSet(fmt2, textSpec) ||
         (vizContext.modern && isTextColorSet(sourceFmt, sourceSpec)) ||
         highlight != null || highlight2 != null)
      {
         elem.setAutoTextColor(false);
      }

      if(graphSize != null) {
         elem.setLayoutSize(graphSize);
      }
   }

   private AestheticRef getTextFiled(ChartRef aggr) {
      if(info.isMultiAesthetic() && aggr instanceof ChartBindable) {
         return ((ChartBindable) aggr).getTextField();
      }

      return info.getTextField();
   }

   private Format getTextFormat(AestheticRef textField) {
      if(textField == null) {
         return null;
      }

      DataRef dataRef = textField.getDataRef();
      Format format = null;

      if(dataRef instanceof ChartRef) {
         CompositeTextFormat compositeTextFormat = ((ChartRef) dataRef).getTextFormat();
         format = GraphUtil.getFormat(compositeTextFormat);
      }

      return format;
   }

   // Build a per-field TextSpec from the user-defined portion of a CompositeTextFormat.
   private static TextSpec buildFieldSpecFromFormat(CompositeTextFormat ctf) {
      if(ctf == null) return null;
      TextFormat userFmt = ctf.getUserDefinedFormat();
      if(userFmt == null) return null;
      Font font = userFmt.isFontDefined() ? userFmt.getFont() : null;
      Color color = userFmt.isColorDefined() ? userFmt.getColor() : null;
      if(font == null && color == null) return null;
      TextSpec spec = new TextSpec();
      if(font != null) spec.setFont(font);
      if(color != null) spec.setColor(color);
      return spec;
   }

   // STATIC item specs in layout order (null = inherit; LayoutTextFrame reads static styling
   // from the TextLayoutItem itself).
   private static TextSpec[] buildStaticSpecs(TextLayout layout) {
      java.util.List<TextSpec> specs = new java.util.ArrayList<>();
      for(TextLayoutItem item : layout.getAllItems()) {
         if(item.getType() == TextLayoutItem.STATIC) {
            specs.add(null);
         }
      }
      return specs.toArray(new TextSpec[0]);
   }

   // Re-base the layout's FIELD indices onto the compacted cols list so the frame iterates
   // by position. Mutates a clone's FIELD items in place.
   private static TextLayout remapLayoutIndices(TextLayout layout, java.util.List<Integer> ordered) {
      java.util.Map<Integer,Integer> pos = new java.util.HashMap<>();
      for(int i = 0; i < ordered.size(); i++) pos.put(ordered.get(i), i);
      TextLayout copy = layout.clone();
      for(TextLayoutRow row : copy.getRows()) {
         for(TextLayoutItem item : row.getItems()) {
            if(item.getType() == TextLayoutItem.FIELD) {
               Integer p = pos.get(item.getFieldIndex());
               item.setFieldIndex(p != null ? p : -1);
            }
         }
      }
      return copy;
   }

   private void setNodeTextBackground(PlotDescriptor plotdesc, TextSpec textSpec,
                                      RelationElement elem)
   {
      // set background so line doesn't cut across text label.
      // a marked chart's box is resolved when the label is drawn
      if(!vizContext.modern && textSpec.getBackground() == null && !elem.isLabelInside()) {
         textSpec.setBackground(GTool.applyAlpha(plotdesc.getBackground(), 0.8));
      }
   }

   protected void applyAlpha(PlotDescriptor plotdesc, GraphElement elem) {
      // a marked single stack layer draws and reads as the plain area
      boolean singleLayer = isSingleStackLayer(elem);

      if(singleLayer) {
         elem.setHint(SINGLE_STACK_LAYER, "true");
      }

      if(plotdesc.getAlpha() >= 0) {
         elem.setHint(GraphElement.HINT_ALPHA, plotdesc.getAlpha());
      }
      else if(elem instanceof AreaElement) {
         // if areas are stacked, shoulding see through the area to the area behind since the
         // value behind the front area is not 'real'.
         if((elem.getCollisionModifier() & GraphElement.MOVE_STACK) != 0 && !singleLayer) {
            elem.setHint(GraphElement.HINT_ALPHA, null);
         }
      }
   }

   private boolean isSingleStackLayer(GraphElement elem) {
      return vizContext.modern && elem instanceof AreaElement &&
         (elem.getCollisionModifier() & GraphElement.MOVE_STACK) != 0 &&
         !hasSeriesDimension(elem) && !hasStackedMeasures(elem);
   }

   // the aggregate's own aesthetics on a multi-style chart, else the chart's
   private boolean hasSeriesDimension(GraphElement elem) {
      ChartBindable bindable = info;
      ChartRef aggr = info.isMultiStyles() && elem.getVarCount() > 0 ?
         getChartRef(elem.getVar(0)) : null;

      if(aggr instanceof ChartBindable) {
         bindable = (ChartBindable) aggr;
      }

      return AbstractChartInfo.hasSeriesDimension(info, bindable);
   }

   private void addDensityContour() {
      if(GraphTypes.isContour(info.getChartType())) {
         DensityForm form = new DensityForm();
         GraphElement elem = graph.getElement(graph.getElementCount() - 1);
         SizeFrame sizes = elem.getSizeFrame();
         ColorFrame colors = elem.getColorFrame();
         boolean brushing = adata == null && bconds != null && !bconds.isEmpty();

         graph.addForm(form);

         // contour brushing using red, same as other visual objects
         if(adata != null) {
            colors = new RedsColorFrame();
         }
         // brushed chart (not the other charts showing brushing)
         else if(brushing) {
            colors = new StaticColorFrame(brushHLColor);

            // only use brushed points for calculating contour for brushing
            form.setPointSelector((vo, graph) -> {
               ElementGeometry gobj = (ElementGeometry) vo.getGeometry();
               ColorFrame cframe = gobj.getElement().getColorFrame();
               DataSet data = gobj.getVisualModel().getDataSet();
               int tidx = gobj.getTupleIndex();

               if(cframe instanceof CompositeColorFrame) {
                  return BrushedMarks.isBrushed(cframe, data, tidx);
               }

               return true;
            });
         }
         // a dark contour draws its seeded Teal in reverse, onto a new frame: without a colour
         // legend, colors is the stored frame itself
         else if(colors != null && colors.getClass() == TealColorFrame.class &&
            drawsDarkContour())
         {
            colors = ReversedTealColorFrame.from((TealColorFrame) colors);
         }

         // when brushing, leave the element colour frames alone: the PointSelector above reads
         // the brush condition off them. that condition is still needed, but on a modern chart it
         // is nested inside the companion frame rather than sitting in the composite itself.
         if(!brushing) {
            // prevent label color to be set to element color in PointVO
            for(int i = 0; i < graph.getElementCount(); i++) {
               if(graph.getElement(i) instanceof PointElement) {
                  graph.getElement(i).setColorFrame(new StaticColorFrame());
               }
            }
         }

         form.setColorFrame(colors);

         PlotDescriptor plot = desc.getPlotDescriptor();

         if(colors instanceof LinearColorFrame) {
            LinearColorFrame colors2 = (LinearColorFrame) colors;
            colors2.setMaxAlpha(Math.abs(plot.getAlpha()));
            colors2.setMinAlpha(Math.min(plot.getContourEdgeAlpha(), 1));

         }

         form.setCellSize(getContourCellSize(plot));
         form.setLevels(plot.getContourLevels());
         form.setBandwidth(plot.getContourBandwidth());
      }
   }

   // the surface is read only for a contour that could draw in reverse
   private boolean drawsDarkContour() {
      VisualFrameWrapper wrapper = info.getColorFrameWrapper();
      int type = info.getChartType();

      return DivergingRamps.drawsDarkDirection(wrapper, type, vizContext, null) &&
         DivergingRamps.drawsDarkDirection(wrapper, type, vizContext,
            DivergingRamps.contourSurface(info, desc, chartFormat, vizContext, graphSize));
   }

   private int getContourCellSize(PlotDescriptor plot) {
      int size = Math.max(1, plot.getContourCellSize());

      // size is treated as the number of cells if the graph is divided into 100 row/col grid.
      if(graphSize != null) {
         double cellSize = Math.min(graphSize.width, graphSize.height) / 100.0;
         size = (int) (Math.min(size, 100) * cellSize);
      }

      return Math.max(2, size);
   }

   private void processColorLegend(LegendsDescriptor legends, GraphElement elem, VisualFrame color)
   {
      LegendDescriptor colorDesc = null;
      CompositeTextFormat format;
      List<String> vars = Arrays.asList(elem.getVars());

      if(legends != null && color != null) {
         colorDesc = GraphUtil.getLegendDescriptor(info, legends, color.getField(), vars,
            ChartArea.COLOR_LEGEND, GraphUtil.isNodeAestheticFrame(color, elem));
      }

      if(colorDesc != null && color != null) {
         LegendSpec legend = color.getLegendSpec();
         Format cfmt = getDefaultFormat(color);

         GraphUtil.setPositionSize(color, colorDesc, legends);
         format = colorDesc.getContentTextFormat();
         legend.setTextSpec(GraphUtil.getTextSpec(format, cfmt, null));
         setLegendProperties(color, colorDesc);
         // a modern title row paints its own fill once
         legend.setTitleFillOnce(vizContext.modern);
         boolean donutTotal = isDonutTotal(info, color);
         // the bars of a Gantt that shows its critical path are drawn red or muted, not by their
         // color field, so their color legend would key colors that are not drawn. the color
         // frame stays, it still keys the tooltip and the selection. the milestones keep theirs
         boolean criticalBars = elem instanceof IntervalElement bars &&
            bars.getCriticalColumns() != null;
         boolean engineShows = !isSparkline() && !donutTotal && !criticalBars;
         boolean authorShows = maxMode ? colorDesc.isMaxModeVisible() : colorDesc.isVisible();
         legend.setVisible(engineShows && authorShows);
         // kept apart from the engine's own hides
         legend.setAuthorHidden(engineShows && !authorShows);
         legend.setGap(VSChartChromeDefaults.resolveLegendGap(
            legends.getGap(), legends.hasGapValue(), vizContext, legends.getLayout()));
         legend.setPadding(VSChartChromeDefaults.resolveLegendPadding(
            legends.getPadding(), legends.hasPaddingValue(), vizContext));

         // if is Composite frame, should set the infos to its guide frame
         if(color instanceof CompositeVisualFrame) {
            VisualFrame gcolor = ((CompositeVisualFrame) color).getGuideFrame();

            if(gcolor != null) {
               LegendSpec gspec = gcolor.getLegendSpec();
               TextSpec spec = legend.getTextSpec();

               if(spec.getFormat() == null) {
                  spec.setFormat(gspec.getTextSpec().getFormat());
               }

               gspec.setTextSpec(legend.getTextSpec());
               GraphUtil.setLegendSpec(gspec, legends);
               // Bug #74360: propagate symbolSize to the guide frame so that
               // "Symbol Size" set on a DC chart legend (CompositeVisualFrame)
               // is actually applied to the rendered legend.
               gspec.setSymbolSize(legend.getSymbolSize());
               gspec.setSymbolRoundCorners(legend.isSymbolRoundCorners());
               gspec.setSymbolDot(legend.isSymbolDot());
               gspec.setTitleFillOnce(legend.isTitleFillOnce());
               gspec.setAuthorHidden(legend.isAuthorHidden());
            }
            // no part shows, the composite's own spec keeps the author's hide
            else {
               color.getLegendSpec().setAuthorHidden(legend.isAuthorHidden());
            }
         }

         // avoid duplicate legend.
         if(elem instanceof LineElement && "true".equals(elem.getHint("_show_point_")) ||
            elem instanceof PointElement && "true".equals(elem.getHint("_show_point_")) ||
            GraphTypes.isContour(info.getChartType()))
         {
            // elem color frame already set, don't change it (StackedMeasuresColorFrame). (61511)
            VisualFrame color0 = elem.getColorFrame();

            if(color0 != null) {
               // need to clone since point/line share the same color frame. (52443)
               color0 = (VisualFrame) color0.clone();
               color0.getLegendSpec().setVisible(false);
               elem.setColorFrame((ColorFrame) color0);
            }
         }
      }
   }

   private boolean isDonutTotal(ChartInfo info, VisualFrame color) {
      if(info.isDonut()) {
         if(color instanceof MultiMeasureColorFrame) {
            return true;
         }
         else if(color instanceof CompositeColorFrame) {
            CompositeColorFrame comp = (CompositeColorFrame) color;

            if(comp.getFrameCount() == 2 && comp.getFrame(1) instanceof MultiMeasureColorFrame)
            {
               return true;
            }
         }
      }

      return false;
   }

   private void processShapeLegend(LegendsDescriptor legends, String var, VisualFrame shpframe) {
      CompositeTextFormat format;
      LegendDescriptor shapeDesc = null;

      if(legends != null && shpframe != null) {
         shapeDesc = GraphUtil.getLegendDescriptor(
            info, legends, shpframe.getField(), var, ChartArea.SHAPE_LEGEND);
      }

      if(shapeDesc != null && shpframe != null) {
         GraphUtil.setPositionSize(shpframe, shapeDesc, legends);
         format = shapeDesc.getContentTextFormat();
         Format ffmt = getDefaultFormat(shpframe);
         LegendSpec legend = shpframe.getLegendSpec();
         legend.setTextSpec(GraphUtil.getTextSpec(format, ffmt, null));
         setLegendProperties(shpframe, shapeDesc);
         legend.setTitleFillOnce(vizContext.modern);
         boolean authorShows = maxMode ? shapeDesc.isMaxModeVisible() : shapeDesc.isVisible();
         legend.setVisible(!isSparkline() && authorShows);
         // kept apart from the engine's own hide
         legend.setAuthorHidden(!isSparkline() && !authorShows);
         legend.setGap(VSChartChromeDefaults.resolveLegendGap(
            legends.getGap(), legends.hasGapValue(), vizContext, legends.getLayout()));
         legend.setPadding(VSChartChromeDefaults.resolveLegendPadding(
            legends.getPadding(), legends.hasPaddingValue(), vizContext));

         // glyphs only; texture and line legends keep their symbols
         if(vizContext.modern && shpframe instanceof ShapeFrame) {
            legend.setSymbolFallbackColor(VSChartChromeDefaults.labelColor(vizContext));
         }
      }
   }

   private void processSizeLegend(LegendsDescriptor legends, String var, VisualFrame size,
                                  boolean hide)
   {
      CompositeTextFormat format;
      LegendDescriptor sizeDesc = null;

      if(legends != null && size != null) {
         sizeDesc = GraphUtil.getLegendDescriptor(
            info, legends, size.getField(), var, ChartArea.SIZE_LEGEND);
      }

      if(sizeDesc != null && size != null) {
         LegendSpec legend = size.getLegendSpec();
         Format sfmt = getDefaultFormat(size);

         GraphUtil.setPositionSize(size, sizeDesc, legends);
         format = sizeDesc.getContentTextFormat();
         legend.setTextSpec(GraphUtil.getTextSpec(format, sfmt, null));
         setLegendProperties(size, sizeDesc);
         legend.setTitleFillOnce(vizContext.modern);
         // if not size binding but no edge size binding.
         boolean nodeSize = info instanceof RelationChartInfo &&
            ((RelationChartInfo) info).getRTNodeSizeField() != null && size.getField() != null &&
            size.getField().equals(BrushDataSet.ALL_HEADER_PREFIX +
                                      ((RelationChartInfo) info).getNodeSizeField().getFullName());
         legend.setVisible(!isSparkline() && !hide && !GraphTypes.isContour(info.getChartType()) &&
                           (maxMode ? sizeDesc.isMaxModeVisible() : sizeDesc.isVisible()) &&
                           size.getField() != null &&
                              (!size.getField().startsWith(BrushDataSet.ALL_HEADER_PREFIX) ||
                               // size legend missing after brushing. (57608, 57623, 57646)
                               nodeSize));
         legend.setGap(VSChartChromeDefaults.resolveLegendGap(
            legends.getGap(), legends.hasGapValue(), vizContext, legends.getLayout()));
         legend.setPadding(VSChartChromeDefaults.resolveLegendPadding(
            legends.getPadding(), legends.hasPaddingValue(), vizContext));

         if(vizContext.modern) {
            legend.setSymbolFallbackColor(VSChartChromeDefaults.labelColor(vizContext));
            legend.setSymbolBorderColor(VSChartChromeDefaults.gridlineColor(vizContext));
         }
      }
   }

   /**
    * Transfers the plot banding properties from PlotDescriptor to PlotSpec
    * @param pdesc PlotDescriptor
    */
   private void addPlotBanding(PlotDescriptor pdesc) {
      final PlotSpec pSpec = graph.getCoordinate().getPlotSpec();

      if(GraphUtil.isXBandingEnabled(info)) {
         final Color xColor = pdesc.getXBandColor();
         pSpec.setXBandColor(xColor);
         pSpec.setXBandSize(pdesc.getXBandSize());
      }

      if(GraphUtil.isYBandingEnabled(info)) {
         final Color yColor = pdesc.getYBandColor();
         pSpec.setYBandColor(yColor);
         pSpec.setYBandSize(pdesc.getYBandSize());
      }
   }

   /**
    * Transfers the plot background properties from PlotDescriptor to PlotSpec
    * @param pdesc PlotDescriptor
    */
   private void addPlotBackgroundColor(PlotDescriptor pdesc) {
      // bg for treemap isn't supported
      if(info.getChartType() == CHART_TREEMAP) {
         return;
      }

      PlotSpec pSpec = graph.getCoordinate().getPlotSpec();
      pSpec.setBackground(pdesc.getBackground());
   }

   private void fixDefaultFormats() {
      fixDefaultFormats(ymeasures, info.getYFields());
      fixDefaultFormats(xmeasures, info.getXFields());
   }

   /**
    * Fix default axis formats so that they match the data model's formats.
    *
    * @param measures the measures to fix the formats of.
    * @param fields   the chart's fields to search the refs of.
    */
   private void fixDefaultFormats(List<String> measures, ChartRef[] fields) {
      for(String measure : measures) {
         Format defaultFormat = getDefaultFormat(measure);
         ChartRef measureRef = getChartRef(measure, true, fields);
         AxisDescriptor axisDescriptor = GraphUtil.getAxisDescriptor(info, measureRef);
         String[] measureArr = {measure};
         CompositeTextFormat measureFormat = getAxisLabelFormat(axisDescriptor, measureArr, false);

         if(defaultFormat instanceof DecimalFormat) {
            measureFormat.getDefaultFormat().getFormat()
               .setFormatSpec(((DecimalFormat) defaultFormat).toPattern());
         }
      }
   }

   private ChartAggregateRef getAggregateRef(String var) {
      ChartRef ref = getChartRef(var);

      if(ref instanceof ChartAggregateRef) {
         return (ChartAggregateRef) ref;
      }

      return null;
   }

   private ChartRef getChartRef(String var) {
      if(var == null) {
         return null;
      }

      return info.getFieldByName(GraphUtil.getOriginalCol(BoxDataSet.getBaseName(var)), true);
   }

   /**
    * Fix the scale of the specified dimension according to the specified
    * chart type.
    */
   protected void fixDScale(String dim, boolean date, int... types) {
      Scale scale = scales.get(dim);
      int type = types[0];
      Class dimType = odata.getType(dim);

      // for line/point date, should use time scale instead.
      // time scale disabled on contour so should not be applied.
      if(!GraphTypes.isPolar(type) && !GraphTypes.isWaterfall(type) &&
         !GraphTypes.isFunnel(type) && !GraphTypes.isContour(type) && date)
      {
         int dtype = getDateType(odata, dim);

         if(dtype != -1) {
            TimeScale tscale = scale instanceof TimeScale ? (TimeScale) scale : new TimeScale(dim);
            tscale.setType(dtype);
            scales.put(dim, tscale);
         }
      }
      // if a number is used as dimension but for line/area chart, it may
      // only because the data needs to be sorted on the value and the
      // display should mimic as if linear scale is used instead of leaving
      // gaps at each end.
      else if(dimType != null && scale instanceof CategoricalScale &&
              Number.class.isAssignableFrom(dimType))
      {
         boolean line = true;

         for(int t1 : types) {
            if(!GraphTypes.isLine(t1) && !GraphTypes.isArea(t1)) {
               line = false;
               break;
            }
         }

         if(line) {
            ((CategoricalScale) scale).setFill(true);
         }
      }
   }

   /**
    * Get the absolute name of the assembly that shows the specified assembly (or a container
    * of it) as its data tip view.
    */
   private static String getTipParent(VSAssembly assembly) {
      Viewsheet vs = assembly == null ? null : assembly.getViewsheet();

      if(vs == null) {
         return null;
      }

      for(Assembly obj : vs.getAssemblies()) {
         if(!(obj.getInfo() instanceof TipVSAssemblyInfo tipInfo) ||
            tipInfo.getTipOption() != TipVSAssemblyInfo.VIEWTIP_OPTION ||
            tipInfo.getTipView() == null)
         {
            continue;
         }

         Assembly tipView = vs.getAssembly(tipInfo.getTipView());

         for(VSAssembly view = assembly; view != null; view = view.getContainer()) {
            if(view == tipView) {
               return ((VSAssembly) obj).getAbsoluteName();
            }
         }
      }

      return null;
   }

   /**
    * Find the time scale type of a date dimension.
    */
   private static int getDateType(DataSet data, String dim) {
      VSDataSet vs = data instanceof VSDataSet ? (VSDataSet) data : null;
      DataSet oodata = data;

      if(vs == null) {
         while(oodata instanceof DataSetFilter) {
            oodata = ((DataSetFilter) oodata).getDataSet();

            if(oodata instanceof VSDataSet) {
               vs = (VSDataSet) oodata;
               break;
            }
         }
      }

      if(vs != null) {
         int index = vs.indexOfHeader(dim);

         if(index >= 0) {
            return vs.getDateType(index);
         }
      }

      return TimeScale.YEAR;
   }

   /**
    * Check if the dimension ref is date type.
    */
   protected static boolean isDate(XDimensionRef dref) {
      boolean others = false;

      // don't use date scale if 'Others' is in the data
      if(dref instanceof VSDimensionRef) {
         RankingCondition cond = ((VSDimensionRef) dref).getRankingCondition();
         others = cond != null && cond.isGroupOthers();
      }

      return dref != null && dref.isDateTime() && dref.getDateLevel() != DateRangeRef.NONE_INTERVAL
         && dref.isTimeSeries() && (dref.getRefType() & DataRef.CUBE) == 0 && !others &&
         DateRangeRef.isDateTime(dref.getDateLevel());
   }

   /**
    * Fix the scale of the specified measure according to the specified
    * chart type.
    */
   protected void fixMScale(String measure, int type) {
      Scale scale0 = scales.get(measure);

      // fix scale for stack chart
      if(GraphTypes.isStack(type) && scale0 instanceof LinearScale) {
         LinearScale scale = (LinearScale) scale0;
         ScaleRange range = scale.getScaleRange();

         // might be a brush range
         if(range instanceof BrushRange) {
            range = ((BrushRange) range).getScaleRange();
         }

         String sname = adata != null ? BrushDataSet.ALL_HEADER_PREFIX + measure : measure;

         if(!info.isSeparatedGraph() && range instanceof StackRange) {
            // merging into one, add field to range
            if(!GraphTypeUtil.isStackMeasures(info, desc)) {
               StackRange range2 = (StackRange) range;
               range2.addStackFields(sname);
            }
         }
         else {
            // apply stack range
            StackRange range2 = new StackRange();
            // don't lose the scale range set for other measures. (59322)
            range2.copyMeasureRanges(scale.getScaleRange());

            if(!info.isSeparatedGraph()) {
               if(!GraphTypeUtil.isStackMeasures(info, desc)) {
                  range2.addStackFields(sname);
               }
            }

            scale.setScaleRange(range2);
         }
      }
      // fix scale for pie
      else if(GraphTypes.isPie(type) && scale0 instanceof LinearScale) {
         LinearScale scale = (LinearScale) scale0;
         // apply stack range
         StackRange range = new StackRange();
         // for pie, always aggregate on absolute value
         range.setAbsoluteValue(true);

         // for pie, do not apply log scale
         if(scale instanceof LogScale) {
            LinearScale scale2 = scale.copyLinearScale();
            List<String> keys = new ArrayList<>(scales.keySet());

            for(int i = 0; i < keys.size(); i++) {
               String key = keys.get(i);
               Object val = scales.get(key);

               if(val.equals(scale)) {
                  scales.put(key, scale2);
               }
            }

            scale = scale2;
            scale0 = scale2;
         }

         // if separate style, we make the pie on top of each other. this is needed to
         // support the donut with a number in middle.
         if(info.isMultiStyles()) {
            // don't lose the scale range set for other measures. (73966)
            range.copyMeasureRanges(scale.getScaleRange());
            range.addStackFields(scale.getFields()[0]);
         }
         // multiple measures in a pie are stacked together
         // see DefaultGraphGenerator.createEGraph0().
         else {
            range.addStackFields(scale.getFields());
         }

         // For multi-style pie (donut), all Y measures share the same scale.
         // Only set the scale range for the first measure; subsequent measures
         // would overwrite the correctly brush-adjusted range set by the first
         // measure's nflds processing. (74234)
         if(!info.isMultiStyles() || ymeasures.indexOf(measure) == 0) {
            scale.setScaleRange(range);
         }
      }
      // fix scale for waterfall
      else if(GraphTypes.isWaterfall(type) && scale0 instanceof LinearScale) {
         LinearScale scale = (LinearScale) scale0;
         // apply stack scale
         StackRange range = new StackRange();
         // turn off stack negative
         range.setStackNegative(false);
         scale.setScaleRange(range);
      }
      // fix scale for pareto
      else if(GraphTypes.isPareto(type) && scale0 instanceof LinearScale) {
         LinearScale scale = (LinearScale) scale0;
         // apply pareto scale for pareto
         ParetoRange range = new ParetoRange();
         scale.setScaleRange(range);
      }
      else if(GraphTypes.isBoxplot(type)) {
         String[] boxfields = {
            measure,
            BoxDataSet.MIN_PREFIX + measure,
            BoxDataSet.Q25_PREFIX + measure,
            BoxDataSet.MEDIUM_PREFIX + measure,
            BoxDataSet.Q75_PREFIX + measure,
            BoxDataSet.MAX_PREFIX + measure
         };
         scale0.setFields(boxfields);
         scale0.setDataFields(boxfields);
         scale0.setMeasure(measure);
      }

      // all data exists? scale should include all header
      if(adata != null && !measure.startsWith(BrushDataSet.ALL_HEADER_PREFIX)) {
         boolean waterfall = GraphTypes.isWaterfall(type);
         boolean boxplot = GraphTypes.isBoxplot(type);
         boolean gantt = GraphTypes.isGantt(type);
         boolean interval = GraphTypes.isInterval(type);
         String aheader = BrushDataSet.ALL_HEADER_PREFIX + measure;

         if(!containsField(scale0, aheader)) {
            String[] flds = scale0.getFields();
            String[] nflds;

            if(waterfall || interval) {
               nflds = new String[flds.length + 2];
            }
            else if(boxplot) {
               nflds = new String[flds.length + 6];
            }
            else if(gantt) {
               nflds = new String[flds.length * 2];
            }
            else {
               nflds = new String[flds.length * 2];
            }

            System.arraycopy(flds, 0, nflds, 0, flds.length);
            nflds[flds.length] = aheader;
            Scale scale2 = scale0.clone();

            // add all header for sum
            if(waterfall) {
               nflds[nflds.length - 1] = SumDataSet.SUM_HEADER_PREFIX + aheader;
            }
            else if(interval) {
               nflds[nflds.length - 1] = BrushDataSet.ALL_HEADER_PREFIX +
                  IntervalDataSet.TOP_PREFIX + measure;
            }
            else if(boxplot) {
               nflds[nflds.length - 1] = BoxDataSet.MIN_PREFIX + aheader;
               nflds[nflds.length - 2] = BoxDataSet.Q25_PREFIX + aheader;
               nflds[nflds.length - 3] = BoxDataSet.MEDIUM_PREFIX + aheader;
               nflds[nflds.length - 4] = BoxDataSet.Q75_PREFIX + aheader;
               nflds[nflds.length - 5] = BoxDataSet.MAX_PREFIX + aheader;
               scale2.setMeasure(aheader);
            }
            else if(gantt) {
               System.arraycopy(flds, 0, nflds, flds.length, flds.length);

               // place ALL fields in the front since TimeScale.init() uses the first
               // field to determine interval.
               for(int i = 0; i < flds.length; i++) {
                  nflds[i + flds.length] = BrushDataSet.ALL_HEADER_PREFIX + flds[i];
               }
            }
            // need all fields for graph with multiple measures. (50184)
            else {
               for(int i = 0; i < flds.length; i++) {
                  nflds[i + flds.length] = BrushDataSet.ALL_HEADER_PREFIX + flds[i];
               }
            }

            scale2.setFields(nflds);
            scale2.setDataFields(nflds);

            for(int i = 0; i < nflds.length; i++) {
               scales.putIfAbsent(nflds[i], scale2);
            }

            List<String> keys = new ArrayList<>(scales.keySet());

            // see comments before about stacking all vars in pie
            if(GraphTypes.isPie(type) && scale2 instanceof LinearScale &&
               // only stack the first measure in pie (for donut with middle piece)
               ymeasures.indexOf(measure) == 0)
            {
               if(((LinearScale) scale2).getScaleRange() instanceof StackRange) {
                  StackRange range = (StackRange) ((LinearScale) scale2).getScaleRange();
                  // should only include the all fields and not the brushed fields.
                  // otherwise a gap will exist in the pie
                  String[] allFields = Arrays.stream(nflds)
                     .filter(f -> f.startsWith(BrushDataSet.ALL_HEADER_PREFIX))
                     .toArray(String[]::new);
                  range.removeAllStackFields();
                  // Only add the first alldata field (e.g., __all__Sum(Total)) as the stacked
                  // group. Adding both __all__Sum(Total) and __all__Sum(Total@Total) would
                  // double-count since they hold equal per-state values, making scale_max 2x
                  // the correct total and causing a half-circle chart. (74234)
                  if(allFields.length > 0) {
                     range.addStackFields(allFields[0]);
                  }
               }
            }

            for(int i = 0; i < keys.size(); i++) {
               String key = keys.get(i);
               Object val = scales.get(key);

               if(val.equals(scale0)) {
                  scales.put(key, scale2);
               }
            }
         }
      }

      Scale scale = scales.get(measure);

      if(scale instanceof LinearScale) {
         ScaleRange range = ((LinearScale) scale).getScaleRange();

         // always replace scale for brush
         if(!(range instanceof BrushRange)) {
            range = new BrushRange(range);
            ((BrushRange) range).setStackMeasures(GraphTypeUtil.isStackMeasures(info, desc));
            ((LinearScale) scale).setScaleRange(range);
         }
      }
   }

   /**
    * Test if contains the specified field.
    */
   private boolean containsField(Scale scale, String fld) {
      String[] flds = scale.getFields();

      for(int i = 0; i < flds.length; i++) {
         if(flds[i].equals(fld)) {
            return true;
         }
      }

      return false;
   }

   /**
    * Fix the scales properties of the specified coord,
    * set the attribute from desc and info.
    */
   protected void fixCoordProperties(Coordinate coord, int chartType) {
      PlotDescriptor plotdesc = desc.getPlotDescriptor();

      if(coord instanceof RectCoord) {
         RectCoord rect = (RectCoord) coord;
         Scale xscale = rect.getXScale();
         AxisDescriptor xdesc = null;

         // the x scale of a rotated coord and the y scale of an upright one are drawn vertically
         applyReadingOrder(xscale, isRotated(rect));
         applyReadingOrder(rect.getYScale(), !isRotated(rect));

         if(xscale != null) {
            xdesc = getAxisDescriptor(xscale, "x");
            assignAxisCSS(xdesc, isRotated(rect) ? "y" : (chartType == 0) ? "x2" : "x");
            String[] flds = xscale.getFields();
            boolean inner = !(xscale instanceof CategoricalScale) ||
               flds.length > 0 && isInnerField("x", flds[0]) &&
                  (!info.isSeparatedGraph() || info.isSeparatedGraph() &&
                     GraphTypes.isRect(info.getRTChartType()));
            CompositeTextFormat format = getAxisLabelFormat(xdesc, flds, false);
            Format fmt2 = GraphUtil.getFormat(format);
            AxisSpec xaxis = createAxisSpec(xdesc, plotdesc, flds, xscale, false, inner, true);
            applyCompactDates(xscale, xaxis, format, flds, inner);

            /* the pie axis can be controlled now so shouldn't change the user set options.
            // fix bug1288772087744, since pie cannot set the property of axis
            // line, so when covert chart type, the "truncate" and "nonull"
            // property should use default value.
            if(isGraphType(GraphTypes.CHART_PIE, GraphTypes.CHART_DONUT, GraphTypes.CHART_3D_PIE)) {
               xaxis.setTruncate(true);
               xdesc.setNoNull(false);
            }
            */

            if(isSparkline()) {
               xaxis.setAxisStyle(AxisSpec.AXIS_NONE);
               xaxis.setGridStyle(0);
               xaxis.setLabelVisible(false);
               xscale.setScaleOption(0);
            }

            if(xscale instanceof TimeScale) {
               ((TimeScale) xscale).setIncrement(xdesc.getIncrement());
               Number min = xdesc.getMinimum();

               if(min != null) {
                  ((TimeScale) xscale).setMin(new Date(min.longValue()));
               }

               Number max = xdesc.getMaximum();

               if(max != null) {
                  ((TimeScale) xscale).setMax(new Date(max.longValue()));
               }

               if(GraphTypeUtil.isHeatMap(info)) {
                  ((TimeScale) xscale).setMaxTicks(GDefaults.AXIS_LABEL_MAX_COUNT);
               }
            }

            if(isTopDownBars() && isTransposedCategories(rect, xscale)) {
               ((CategoricalScale) xscale).setReversed(true);
               topDownApplied = true;
            }

            if(xscale instanceof LinearScale) {
               applyAxisDescriptor((LinearScale) xscale, xdesc);
            }
            // the categories of a horizontal chart or a Gantt's tasks
            else if(format.getRotation() == null && isTransposedCategories(rect, xscale) &&
                    isModernLabelAxis(xaxis, true))
            {
               setModernColumnLimit(xaxis, xscale, ydims);
            }
            // rotate the labels if auto and too crowded
            else if(xmeasures.size() == 0 && format.getRotation() == null) {
               setDefaultRotation(xaxis, xscale, xdims, rect.getYScale(), true);
            }

            if(inner) {
               setAbbreviate(xscale, xaxis, fmt2, !isRotated(rect));
            }

            if(info instanceof VSChartInfo && ((VSChartInfo) info).isAppliedDateComparison()) {
               setupDateComparisonAxis(xscale, xdesc, inner, format, xaxis, !isRotated(rect));
            }

            xscale.setAxisSpec(xaxis);

            if(xdesc.isNoNull() ||
               // @by: ChrisSpagnoli bug1425017643634 2015-3-30
               // Also filter nulls from Scale if ProjectTrendLineForward set
               (inner && info.canProjectForward() && plotdesc.getProjectTrendLineForward() > 0))
            {
               xscale.setScaleOption(xscale.getScaleOption() | Scale.NO_NULL);
            }
         }

         Scale yscale = rect.getYScale();

         if(yscale != null) {
            AxisDescriptor ydesc = getAxisDescriptor(yscale, "y");
            assignAxisCSS(ydesc, isRotated(rect) ? "x" : "y");
            boolean inner = setupYScale(yscale, ydesc, rect, false);

            if(inner) {
               GraphDefault.setScaleOptions(this, rect, xscale, yscale);
            }
            // period dim can be on the left of the facet
            else if(info instanceof VSChartInfo && ((VSChartInfo) info).isAppliedDateComparison()) {
               CompositeTextFormat format = getAxisLabelFormat(ydesc, yscale.getFields(), false);
               setupDateComparisonAxis(yscale, ydesc, inner, format, yscale.getAxisSpec(), false);
            }

            if(ydesc.isNoNull()) {
               yscale.setScaleOption(yscale.getScaleOption() | Scale.NO_NULL);
            }

            // axis scale for funnel is not very meaningful since the bar is centered.
            if(isGraphType(GraphTypes.CHART_FUNNEL) && yscale instanceof LinearScale) {
               yscale.getAxisSpec().setLabelVisible(false);

               // axis color can't be controlled by user. use the x axis.
               if(xdesc != null) {
                  VizContext ctx = vizContext;
                  yscale.getAxisSpec().setLineColor(
                     VSChartChromeDefaults.resolveAxisLineColor(xdesc.getLineColor(), ctx));
                  yscale.getAxisSpec().setLineVisible(xdesc.isLineVisible());
                  copySeededOff(xscale.getAxisSpec(), yscale.getAxisSpec());

                  // modern keeps the value line off unless the author set the stage line
                  if(ctx.modern && !xdesc.isUserLineVisible()) {
                     seedLineOff(yscale.getAxisSpec());
                  }
               }
            }
         }

         Scale yscale2 = rect.getYScale2();

         if(yscale2 != null) {
            AxisDescriptor y2desc = getAxisDescriptor(yscale2, "y");

            if(y2desc.isNoNull()) {
               yscale2.setScaleOption(yscale2.getScaleOption() | Scale.NO_NULL);
            }
         }
      }
      else if(coord instanceof AbstractParallelCoord) {
         Scale[] scales = coord.getScales();

         for(int i = 0; i < scales.length; i++) {
            AxisSpec axis = newAxisSpec();
            Scale scale = scales[i];

            if(scale.getFields() == null || scale.getFields().length <= 0) {
               continue;
            }

            if(!GraphTypeUtil.containsAggregate(scale.getFields()[0], info)) {
               continue;
            }

            AxisDescriptor axisD = getAxisDescriptor(scale, null);
            setupAxisSpec(axis, axisD, scale.getFields(), false, scale instanceof LinearScale);

            if(vizContext.modern) {
               // the rings take the plot's Y grid, the spokes the gridline neutral
               axis.setGridStyle(plotdesc.getYGridStyle());
               axis.setGridColor(plotdesc.getYGridColor());
               axis.setLineColor(
                  VSChartChromeDefaults.resolveSpokeColor(axisD.getLineColor(), vizContext));
            }

            if(scale instanceof TimeScale) {
               ((TimeScale) scale).setIncrement(axisD.getIncrement());
               Number min = axisD.getMinimum();

               if(min != null) {
                  ((TimeScale) scale).setMin(new Date(min.longValue()));
               }

               Number max = axisD.getMaximum();

               if(max != null) {
                  ((TimeScale) scale).setMax(new Date(max.longValue()));
               }
            }

            if(scale instanceof LinearScale) {
               applyAxisDescriptor((LinearScale) scale, axisD);
            }

            scale.setAxisSpec(axis);
         }
      }
      else if(coord instanceof MekkoCoord) {
         Scale[] scales = coord.getScales();

         for(int i = 0; i < scales.length; i++) {
            Scale scale = scales[i];

            if(scale.getFields() == null || scale.getFields().length <= 0) {
               continue;
            }

            String[] flds = scale.getFields();
            AxisDescriptor axisD = getAxisDescriptor(scale, i == 1 ? "y" : "x");
            boolean isY = scale instanceof LinearScale;
            AxisSpec axis = createAxisSpec(axisD, plotdesc, flds, scale, false, true, !isY);

            setupAxisSpec(axis, axisD, scale.getFields(), false, isY);

            if(axisD.isNoNull()) {
               scale.setScaleOption(scale.getScaleOption() | Scale.NO_NULL);
            }

            if(isY) {
               axis.getTextSpec().setFormat(NumberFormat.getPercentInstance());
            }
            // the region names of a marked chart are cut at the label limit and read flat
            else if(flds[0].equals(((MekkoCoord) coord).getDim()) &&
                    isModernLabelAxis(axis, true) &&
                    getAxisLabelFormat(axisD, flds, false).getRotation() == null)
            {
               axis.getTextSpec().setRotation(0);
               axis.setLabelLimit(ModernLabelRule.limitPx(axis.getTextSpec().getFont()));
            }

            scale.setAxisSpec(axis);
         }
      }
      else if(coord instanceof PolarCoord) {
         final PolarCoord polarCoord = (PolarCoord) coord;
         fixPieCoord(polarCoord);
         final Coordinate underlyingCoordinate = polarCoord.getCoordinate();

         if(getSizeFrame(null) != null && !fake) {
            underlyingCoordinate.transpose();
            polarCoord.setType(PolarCoord.THETA_RHO);

            if(chartType == GraphTypes.CHART_DONUT) {
               underlyingCoordinate.reflect(false);
            }
         }
         else {
            polarCoord.setType(PolarCoord.THETA);
         }
      }
   }

   // setup date comparison axis defaults.
   private void setupDateComparisonAxis(Scale xscale, AxisDescriptor xdesc, boolean inner,
                                        CompositeTextFormat format, AxisSpec xaxis,
                                        boolean horizontal)
   {
      boolean showDates = DateComparisonUtil.showPartAsDates(dateComparison);
      VSChartInfo vsinfo = (VSChartInfo) info;
      ChartRef partCol = Arrays.stream(vsinfo.getRuntimeDateComparisonRefs())
         .filter(a -> a instanceof VSChartDimensionRef)
         .reduce((a, b) -> b).orElse(null);
      String field = xscale.getFields().length > 0 ? xscale.getFields()[0] : null;
      boolean isPartCol = partCol != null && field != null && field.equals(partCol.getFullName());
      boolean multiLine = showDates && isPartCol ||
         dateComparison.getPeriods() instanceof CustomPeriods && (inner || isPartCol);
      ChartRef ref = field == null ? null : vsinfo.getFieldByName(field, true);
      boolean isDcDataGroupCol = ref instanceof VSDimensionRef &&
         ((VSDimensionRef) ref).getNamedGroupInfo() instanceof DCNamedGroupInfo;

      // multi-line labels for dc chart.
      if(multiLine) {
         DateComparisonFormat fmt = null;

         if(showDates && dateComparison.getPeriods() instanceof StandardPeriods) {
            Format userFormat = null;

            if(!format.getUserDefinedFormat().getFormat().isEmpty()) {
               userFormat = xaxis.getTextSpec().getFormat();
            }

            fmt = GraphFormatUtil.getDateComparisonFormat(
               (VSChartInfo) info, dateComparison, data, xscale, userFormat);
            xaxis.getTextSpec().setFormat(fmt);
         }

         if(isPartCol) {
            boolean evenLineSpacing = !dateComparison.isShowMostRecentDateOnly();
            ChartRef[] refs = horizontal ? vsinfo.getRTXFields() : vsinfo.getRTYFields();

            if(evenLineSpacing && refs != null && refs.length > 1 &&
               !Tool.equals(refs[refs.length - 2].getFullName(), xscale.getFields()[0]))
            {
               evenLineSpacing = false;
            }

            // for multi-line label, spread it out so the lines matches the corrresponding bar
            // positions better. the gap is between the bars (which has a size of 25,
            // @see ChartDcProcessor.fixDcSizeFrame).
            xaxis.getTextSpec().setLineSpacing(evenLineSpacing ? 5 / 30.0 : Double.NaN);
         }

         xaxis.setLastOrAll(true);
         setDcFormat(xscale, xaxis);
         boolean autoRotation = xdesc.getAxisLabelTextFormat().getRotation() == null;

         if(horizontal) {
            long dims = Arrays.stream(info.getRTXFields())
               .filter(a -> a instanceof VSChartDimensionRef).count();
            // x (part) axis is now at top, if there are other dimension on the facet
            // (levels between date part, e.g. week-of-year and the bottom date, e.g. year)
            // there will be much more space per date part label, and displaying labels on top
            // horizontally looks better when there is only a single line.
            // if multiple lines, display labels vertically on top.
            boolean onlyShowMostRecentDate = fmt != null ?
               fmt.isDisplayShortDate() : dateComparison.isShowMostRecentDateOnly();
            boolean horLabel = !isDcDataGroupCol &&
               !DateComparisonUtil.isShowFullDay(partCol) && onlyShowMostRecentDate && dims >= 2;

            if(!isDcDataGroupCol && dateComparison.getPeriods() instanceof CustomPeriods &&
               xscale.getValues() != null)
            {
               Object[] values = xscale.getValues();

               List shortLabels = Arrays.stream(values)
                  .filter(v -> v instanceof DCMergeDatesCell)
                  .filter(cell -> ((DCMergeDatesCell) cell).getShortLabelFormat() != null)
                  .collect(Collectors.toList());

               if(shortLabels.size() == values.length) {
                  horLabel = true;
               }
            }

            if(horLabel && autoRotation) {
               xaxis.getTextSpec().setRotation(0);
               //xaxis.setAxisSize(0);
            }
            else if(!horLabel && autoRotation) {
               xaxis.getTextSpec().setRotation(90);
               //xaxis.setAxisSize(0);
            }
         }
         // axis at left, don't rotate
         else {
            if(xaxis.getTextSpec().getRotation() != 0 && autoRotation) {
               xaxis.getTextSpec().setRotation(0);
            }

            // lines reverse while the bars read bottom-up (classic), and read
            // top-down with the bars on a marked horizontal bar
            xaxis.getTextSpec().setReverseLines(reverseDcLines());
         }
      }
   }

   private void fixPieCoord(PolarCoord polar) {
      for(Scale xscale: polar.getScales()) {
         if(xscale != null) {
            AxisDescriptor xdesc = getAxisDescriptor(xscale, null);
            String[] flds = xscale.getFields();
            CompositeTextFormat format = getAxisLabelFormat(xdesc, flds, false);
            Format fmt2 = GraphUtil.getFormat(format);
            xscale.getAxisSpec().getTextSpec().setFormat(fmt2);
         }
      }
   }

   // set AxisSpec from axis descriptor
   protected void setupAxisSpec(AxisSpec axis, AxisDescriptor axisD, String[] flds, boolean secondary,
                                boolean linear)
   {
      VizContext ctx = vizContext;
      CompositeTextFormat format = getAxisLabelFormat(axisD, flds, secondary);
      // should only use the first field's default format (e.g. date comparison %change&value)
      String fld = flds.length > 0 ? flds[0] : null;

      if(fld != null) {
         fld = ElementVO.getBaseName(fld);
      }

      Format fmt = fld != null ? getDefaultFormat(fld) : null;
      fmt = fmt == null && fld != null ? getDefaultFormat(ChartAggregateRef.getBaseName(fld)) : fmt;
      // modern chrome: unify the axis line with the gridlines when it is still the legacy default
      axis.setLineColor(VSChartChromeDefaults.resolveAxisLineColor(axisD.getLineColor(), ctx));
      axis.setLineVisible(!maxMode && axisD.isLineVisible() ||
                          maxMode && axisD.isMaxModeLineVisible(ctx));

      if(ctx.modern && !axisD.isUserLineVisible() && !axisD.isLineVisible() &&
         (!maxMode || axisD.isMaxModeLineVisible()))
      {
         seededOffLines.add(axis);
      }

      axis.setTickVisible(axisD.isTicksVisible());
      axis.setTextSpec(GraphUtil.getTextSpec(format, fmt, null));
      axis.setLabelVisible(!maxMode && axisD.isLabelVisible() || maxMode && axisD.isMaxModeLabelVisible());
      axis.setTextFrame(axisD.getTextFrame());
      axis.setTruncate(axisD.isTruncate());
      axis.setLabelGap(VSChartChromeDefaults.resolveAxisLabelGap(
         axisD.getLabelGap(), axisD.hasLabelGapValue(), ctx));
      // Bug #74171: pareto uses the right y-axis for its percentage scale, so
      // labelOnSecondaryAxis would hide the primary measure axis. Ignore the setting for
      // measure (linear) axes only; dimension axes on y are not affected. (Bug #74191)
      axis.setLabelOnSecondaryAxis(axisD.isLabelOnSecondaryAxis() &&
                                   !(GraphTypes.isPareto(info.getChartType()) && linear));
   }

   private void assignAxisCSS(AxisDescriptor axisDesc, String axis) {
      axisDesc.setAxisCSS(axis);
   }

   /**
    * A vertical category axis is laid out bottom-up, so the first value of a sort is drawn
    * at the bottom. When the chart asks for its sorts to read top-down, reverse such an
    * axis if its dimension is sorted by value or by a manual order. Label orders are left
    * as they are, since the default order is the same as an ascending label sort.
    */
   private void applyReadingOrder(Scale scale, boolean vertical) {
      if(!vertical || !(scale instanceof CategoricalScale) ||
         !desc.getPlotDescriptor().isSortReadsTopDown())
      {
         return;
      }

      int type = info.getRTChartType();
      String[] fields = scale.getFields();

      // funnel and gantt are already laid out top-down, and pareto sorts by value on its own
      if(GraphTypes.isFunnel(type) || GraphTypes.isGantt(type) || GraphTypes.isPareto(type) ||
         fields.length == 0 || !(getChartRef(fields[0], true, null) instanceof XDimensionRef dim))
      {
         return;
      }

      // a time series is always in time order, and a numeric bin's manual list is its
      // natural order rather than a requested one
      if(dim.isDateTime() && dim.isTimeSeries() || dim.getFullName().startsWith("Range@")) {
         return;
      }

      int order = dim.getOrder();
      List<?> manualOrder = dim.getManualOrderList();

      if(order == XConstants.SORT_VALUE_ASC || order == XConstants.SORT_VALUE_DESC ||
         (order & XConstants.SORT_SPECIFIC) != 0 && manualOrder != null && !manualOrder.isEmpty())
      {
         ((CategoricalScale) scale).setReversed(true);
      }
   }

   /**
    * Set Y scale spec.
    * @return true if the coord is an inner coord.
    */
   protected boolean setupYScale(Scale yscale, AxisDescriptor ydesc,
                                 RectCoord rect, boolean secondary)
   {
      String[] flds = yscale.getFields();
      CompositeTextFormat format = getAxisLabelFormat(ydesc, flds, secondary);
      Format fmt2 = GraphUtil.getFormat(format);
      boolean inner = !(yscale instanceof CategoricalScale) ||
         flds.length > 0 && isInnerField("y", flds[0]) &&
         GraphTypes.isRect(info.getRTChartType());
      PlotDescriptor plotdesc = desc.getPlotDescriptor();
      AxisSpec yaxis = createAxisSpec(ydesc, plotdesc, flds, yscale, secondary, inner, false);
      applyCompactDates(yscale, yaxis, format, flds, inner);

      if(isSparkline()) {
         yaxis.setAxisStyle(AxisSpec.AXIS_NONE);
         yaxis.setGridStyle(0);

         if(graph.getElementCount() > 0 && graph.getElement(0) instanceof LineElement) {
            yscale.setScaleOption(0);
         }
         else {
            yscale.setScaleOption(Scale.ZERO);
         }
      }

      if(yscale instanceof TimeScale) {
         ((TimeScale) yscale).setIncrement(ydesc.getIncrement());
         Number min = ydesc.getMinimum();

         if(min != null) {
            ((TimeScale) yscale).setMin(new Date(min.longValue()));
         }

         Number max = ydesc.getMaximum();

         if(max != null) {
            ((TimeScale) yscale).setMax(new Date(max.longValue()));
         }
      }

      if(yscale instanceof LinearScale) {
         applyAxisDescriptor((LinearScale) yscale, ydesc);

         // if a fake column, we display a single point for the data and
         // make the output look almost like a table, don't draw y scale
         if(fake && flds.length > 0 && flds[0].equals("value")) {
            Scale xscale = rect.getXScale();

            // the axis line for the fake should be same as the real x.
            // if x line is hidden, we shouldn't draw the fake axis line
            // @by larryl, see getAxisDescriptor(Scale). If ydims exists,
            // the line visibility/color is copied from ydim
            if(xscale != null && !(!info.isInvertedGraph() && ydims.size() > 0)) {
               AxisDescriptor xdesc = getAxisDescriptor(xscale, "x");
               // if facet, leave the grid to be controlled by facet coord
               boolean yline = ydims.size() == 0 && xdesc.isLineVisible() ||
                  ydims.size() > 0 &&
                  getAxisDescriptor(ydims.get(ydims.size() - 1)).isLineVisible();

               yaxis.setLineVisible(yline);
               yaxis.setLineColor(xscale.getAxisSpec().getLineColor());
            }

            yaxis.setLabelVisible(false);
            yaxis.setTickVisible(false);
            yaxis.setGridStyle(0);

            LinearScale linear = (LinearScale) yscale;
            linear.setMin(isStackedGraph() ? 1 : 0);
            linear.setMax(2); // point at middle (value = 1)
         }
      }
      // rotate the labels if auto and too crowded
      else if(xmeasures.size() > 0 && format.getRotation() == null) {
         setDefaultRotation(yaxis, yscale, ydims, null, false);
      }
      // any other category axis on Y, such as a heat map's rows, reads as a column
      else if(format.getRotation() == null && isYCategories(yscale, inner) &&
              isModernLabelAxis(yaxis, false))
      {
         setModernColumnLimit(yaxis, yscale, ydims);
      }

      if(inner) {
         setAbbreviate(yscale, yaxis, fmt2, isRotated(rect));
      }

      yscale.setAxisSpec(yaxis);

      return inner;
   }

   // Apply settings in AxisDescriptor to linear scale
   protected void applyAxisDescriptor(LinearScale linear, AxisDescriptor ydesc) {
      if(GraphTypes.isFunnel(info.getChartType())) {
         return;
      }

      linear.setIncrement(ydesc.getIncrement());
      linear.setMinorIncrement(ydesc.getMinorIncrement());

      if(ydesc.getMaximum() != null) {
         setMax(linear, ydesc.getMaximum());
      }

      if(ydesc.getMinimum() != null) {
         setMin(linear, ydesc.getMinimum());
      }
   }

   /**
    * Create an axis spec with the style of the chart's look. The engine default is the classic
    * double axis (plot frame); only a modern chart asks for the single axis. (Bug #82505)
    */
   protected final AxisSpec newAxisSpec() {
      AxisSpec spec = new AxisSpec();

      if(vizContext.modern) {
         spec.setModernSingleAxis();
      }

      return spec;
   }

   // Create AxisSpec from AxisDescriptor and PlotDescriptor
   protected AxisSpec createAxisSpec(AxisDescriptor xdesc, PlotDescriptor plotdesc,
                                     String[] flds, Scale scale, boolean secondary,
                                     boolean inner, boolean x)
   {
      AxisSpec spec = newAxisSpec();
      boolean inverted = info.isInvertedGraph();

      if(x) {
         // should use outer axis color for outer grid line in facet. (57435)
         if(inner) {
            spec.setGridColor(plotdesc.getXGridColor());
         }

         spec.setGridStyle(plotdesc.getXGridStyle());
      }
      else {
         if(inner) {
            spec.setGridColor(plotdesc.getYGridColor());
         }

         spec.setGridStyle(plotdesc.getYGridStyle());
      }

      // facet grid covered by treemap vo. (59666)
      spec.setGridOnTop(GraphTypes.isTreemap(info.getRTChartType()) ||
                           plotdesc.isFacetGrid() && GraphTypeUtil.isHeatMap(info));
      // extend facet grid to between inner axis labels for heatmap.
      // may consider other chart types in the future.
      spec.setFacetGrid(plotdesc.isFacetGrid() && GraphTypeUtil.isHeatMap(info));

      spec.setGridBetween(fake);
      boolean width = inverted && inner && x || !(inverted && inner) && !x;
      spec.setAxisSize(width ? xdesc.getAxisWidth() : xdesc.getAxisHeight());
      // reserves space for the outermost axis label so it fits without being moved; the only
      // reader is RectCoord.getAxisMargin. this is not PlotDescriptor.isInPlot ("Keep Elements
      // in Plot") despite the name. (76291)
      spec.setInPlot("true".equals(SreeEnv.getProperty("graph.axis.inplot")));

      if(scale instanceof TimeScale) {
         // if chart is a continuous drawing (instead of discrete points/bars).
         boolean continous = isGraphType(CHART_LINE, CHART_LINE_STACK,
                                         CHART_AREA, CHART_AREA_STACK);
         // increase label spacing if not necessary to have a label per point/bar. (51399, 57512)
         spec.setMaxLabelSpacing(continous ? 3 : 2);
      }

      setupAxisSpec(spec, xdesc, flds, secondary, scale instanceof LinearScale);
      ModernZeroLine.apply(spec, zeroLineType(flds), scale, x, secondary, vizContext);
      addHighlightToAxis(spec, flds);

      return spec;
   }

   // the chart type of the axis's own measure on a multi-style chart, else the chart's type
   private int zeroLineType(String[] flds) {
      if(info.isMultiStyles() && flds != null && flds.length > 0) {
         ChartRef ref = info.getFieldByName(flds[0], true);
         ref = ref == null ? info.getFieldByName(ElementVO.getBaseName(flds[0]), true) : ref;

         if(ref instanceof ChartAggregateRef agg) {
            return agg.getRTChartType();
         }
      }

      return info.getRTChartType();
   }

   CompositeTextFormat getAxisLabelFormat(AxisDescriptor desc,
                                                  String[] fields, boolean secondary)
   {
      if(fields == null || fields.length == 0 || secondary) {
         return desc.getAxisLabelTextFormat();
      }

      CompositeTextFormat fmt = null;

      if(info instanceof CandleChartInfo) {
         for(String field : fields) {
            final CompositeTextFormat columnLabelTextFormat = desc.getColumnLabelTextFormat(field);

            if(columnLabelTextFormat != null) {
               fmt = desc.getColumnLabelTextFormat(field);
               break;
            }
         }
      }
      else {
         String col = fields[0];
         // this uses column specific format for x dimension. not sure why y dimension
         // is not applied the same logic (at least for inverted chart). if we change
         // this, will need to transform the xml so it's backward compatible.
         fmt = info.isSeparatedGraph() || xdimlabels.containsKey(col) ?
            desc.getColumnLabelTextFormat(col) : null;
      }

      if(fmt == null) {
         fmt = desc.getAxisLabelTextFormat();
      }

      return fmt;
   }

   /**
    * Check if the author set the label colour of a y axis, read from the descriptor and label
    * format the axis is built with.
    */
   boolean isAuthorAxisLabelColor(Scale yscale) {
      AxisDescriptor ydesc = getAxisDescriptor(yscale, "y");
      CompositeTextFormat format = getAxisLabelFormat(ydesc, yscale.getFields(), false);
      return format != null && format.getUserDefinedFormat().isColorDefined();
   }

   /**
    * If using default format and un-rotated label, allow abbreviation.
    * @param hor true if this axis is horizontal
    */
   private void setAbbreviate(Scale scale, AxisSpec axis, Format fmt, boolean hor) {
      Format fmt0 = axis.getTextSpec().getFormat();

      // abbrevate date only if using default format
      if(scale instanceof TimeScale && fmt0 != null && fmt == null) {
         axis.setAbbreviate(true);
      }

      if(fmt == null || axis.getTextSpec().getRotation() != 0) {
         return;
      }

      /*
      if(fmt instanceof DecimalFormat) {
         String percent = ((DecimalFormat) NumberFormat.getPercentInstance()).toPattern();
         String currency = ((DecimalFormat) NumberFormat.getCurrencyInstance()).toPattern();
         String str = ((DecimalFormat) fmt).toPattern();

         if(str.equals(percent)) {
            // only abbreviate percent on horizontal axis otherwise the
            // labels won't line up
            if(hor) {
               axis.setAbbreviate(true);
            }
         }
         // only show currency on the first value
         else if(str.equals(currency)) {
            axis.setAbbreviate(true);
         }
      }
      */
   }

   /**
    * Get inner most dimension or measure.
    */
   private boolean isInnerField(String type, String field) {
      boolean isX = "x".equals(type);
      ArrayList<String> list = new ArrayList<>();

      if(isX && !info.isInvertedGraph() || !isX && info.isInvertedGraph()) {
         if(xmeasures.size() > 0) {
            return xmeasures.contains(field);
         }
         else if(containsOnlyDims(type)) {
            list = xdims;
         }
      }
      else {
         if(ymeasures.size() > 0) {
            return ymeasures.contains(field);
         }
         else if(containsOnlyDims(type)) {
            list = ydims;
         }
      }

      String field0 = list.size() == 0 ? null : list.get(list.size() - 1);
      return Tool.equals(field, field0);
   }

   /**
    * Check if x or y only contains dimensions.
    */
   private boolean containsOnlyDims(String type) {
      boolean isX = "x".equals(type);

      if(isX && !info.isInvertedGraph() || !isX && info.isInvertedGraph()) {
         return xdims.size() > 0 && xmeasures.size() == 0;
      }
      else {
         return ydims.size() > 0 && ymeasures.size() == 0;
      }
   }

   /**
    * Check whether a chartRef should be treated as a dimension during graph
    * construction.
    * @return true if ref should be treated as a dimension
    */
   protected boolean isDimensionRef(ChartRef ref) {
      return GraphUtil.isDimension(ref);
   }

   /**
    * Creates a dim name/label for a chartRef and adds them to the list of dim
    * names, and to the map of dim labels. Also, this will create a Categorical
    * Scale for the dimension name.
    * @param ref dim ChartRef
    * @param names dim names
    * @param labels dim labels
    */
   private void addDimScale(ChartRef ref, List<String> names,
                            Map<String, String> labels)
   {
      String name = GraphUtil.getName(ref);
      String label = GraphUtil.getCaption(ref);
      label = Tool.localize(label);

      // ignore empty ones
      if(name != null && name.length() > 0) {
         names.add(name);
         labels.put(name, label);
         scales.put(name, new CategoricalScale(name));
      }
   }

   /**
    * Add all the x dimensions.
    */
   protected void addXDFields() {
      // add x dimension field
      for(ChartRef ref : info.getRTXFields()) {
         if(isDimensionRef(ref)) {
            addDimScale(ref, xdims, xdimlabels);
         }
      }
   }

   /**
    * Add all the x measures.
    */
   protected void addXMFields(boolean combined) {
      final List<ChartAggregateRef> chartRefs = getChartMeasureRefs(info.getRTXFields());

      if(chartRefs.isEmpty()) {
         return;
      }

      if(!combined) {
         for(ChartAggregateRef ref : chartRefs) {
            final String name = GraphUtil.getName(ref);
            String label = XCube.SQLSERVER.equals(cubeType) ? name :
               GraphUtil.getCaption(ref);
            label = Tool.localize(label);

            if(xmeasures.contains(name)) {
               continue;
            }

            xmeasures.add(name);
            xmeasurelabels.put(name, label);

            int index2 = data.indexOfHeader(name);

            if(index2 < 0) {
               throw new ColumnNotFoundException(
                  Catalog.getCatalog().getString("common.viewsheet.aggrInvalid", name));
            }

            AxisDescriptor axis = getAxisDescriptor(name);
            Scale scale = createScale(axis, data, new String[] {name},
               new ChartAggregateRef[] {ref});
            scales.put(name, scale);
         }
      }
      else {
         List<String> aflds = new ArrayList<>();

         for(ChartAggregateRef ref : chartRefs) {
            final String name = GraphUtil.getName(ref);
            String label = XCube.SQLSERVER.equals(cubeType) ?
               GraphUtil.getName(ref) : GraphUtil.getCaption(ref);
            label = Tool.localize(label);

            int index2 = data.indexOfHeader(name);

            if(index2 < 0) {
               throw new MessageException(
                  Catalog.getCatalog().getString("common.viewsheet.aggrInvalid", label));
            }

            if(xmeasures.contains(name)) {
               continue;
            }

            xmeasures.add(name);
            xmeasurelabels.put(name, label);
            aflds.add(name);
         }

         AxisDescriptor axis = getAxisDescriptor(xmeasures.get(0));

         ChartAggregateRef[] refArray = new ChartAggregateRef[chartRefs.size()];
         Scale xscale = createScale(axis, data,
                                    aflds.toArray(new String[0]),
                                    chartRefs.toArray(refArray));

         for(String afld : aflds) {
            // special case, xmeasure might be y measure too
            scales.putIfAbsent(afld, xscale);
         }
      }
   }

   /**
    * Add all the y dimensions.
    */
   protected void addYDFields() {
      ChartRef[] refs = info.getRTYFields();

      // add y dimension field
      for(int i = 0; i < refs.length; i++) {
         if(isDimensionRef(refs[i])) {
            addDimScale(refs[i], ydims, ydimlabels);
         }
      }
   }

   /**
    * Looks through an array of ChartRefs and extracts those that are needed
    * for measures.
    * @param refs Array of ChartRefs.
    * @return A set containing the ChartAggregateRefs for measure creation.
    */
   private List<ChartAggregateRef> getChartMeasureRefs(ChartRef[] refs) {
      return Arrays.stream(refs)
         .filter(r -> !isDimensionRef(r))
         .map(r -> (ChartAggregateRef) r)
         .collect(Collectors.toList());
   }

   /**
    * Add all the y measures.
    */
   protected void addYMFields(boolean combined) {
      final List<ChartAggregateRef> chartRefs = getChartMeasureRefs(info.getRTYFields());

      if(chartRefs.isEmpty()) {
         return;
      }

      if(!combined) {
         for(ChartAggregateRef ref : chartRefs) {
            String name = GraphUtil.getName(ref);
            String label = XCube.SQLSERVER.equals(cubeType) ? name : GraphUtil.getCaption(ref);
            label = Tool.localize(label);

            if(ymeasures.contains(name)) {
               continue;
            }

            ymeasures.add(name);
            ymeasurelabels.put(name, label);

            int index2 = data.indexOfHeader(name);

            if(index2 < 0) {
               throw new MessageException(
                  Catalog.getCatalog().getString("common.viewsheet.aggrInvalid", name));
            }

            AxisDescriptor axis = getAxisDescriptor(name);
            Scale scale = createScale(axis, data, new String[] {name},
               new ChartAggregateRef[] {ref});
            scales.put(name, scale);
         }
      }
      else {
         List<String> yflds = new ArrayList<>();
         int y2Cnt = 0;

         for(ChartAggregateRef ref : chartRefs) {
            String name = GraphUtil.getName(ref);
            String label = XCube.SQLSERVER.equals(cubeType) ?
               GraphUtil.getName(ref) : GraphUtil.getCaption(ref);
            label = Tool.localize(label);

            int index2 = data.indexOfHeader(name);

            if(index2 < 0) {
               throw new MessageException(
                  Catalog.getCatalog().getString("common.viewsheet.aggrInvalid", label));
            }

            if(ymeasures.contains(name)) {
               continue;
            }

            ymeasurelabels.put(name, label);

            // place secondary y at the end so the default format for it won't be used.
            if(ref.isSecondaryY()) {
               ymeasures.add(name);
               yflds.add(name);
               y2Cnt++;
            }
            else {
               ymeasures.add(ymeasures.size() - y2Cnt, name);
               yflds.add(yflds.size() - y2Cnt, name);
            }
         }

         AxisDescriptor axis = getAxisDescriptor(ymeasures.get(0));
         Scale yscale = createScale(axis, data, yflds.toArray(new String[0]),
                                    chartRefs.toArray(new ChartAggregateRef[0]));

         for(String afld : yflds) {
            scales.put(afld, yscale);
         }
      }
   }

   /**
    * Get the default measure scale for the specified measures.
    */
   private Scale createMeasureScale(DataSet data, String[] cols, XAggregateRef[] refs) {
      // impossible to share categorical scale for multiple measure
      if(refs == null || refs.length > 1 || data == null) {
         return new LinearScale(cols);
      }

      Class cls = data.getType(cols[0]);
      boolean number = AssetUtil.isNumberType(refs[0].getDataType()) ||
         Number.class.isAssignableFrom(cls);
      boolean date = XSchema.isDateType(refs[0].getDataType());
      boolean forceLinear = GraphTypes.isWaterfall(info.getChartType());

      // if date/time and not aggregated (or min/max), use time scale
      // for gantt style charts
      if(Date.class.isAssignableFrom(cls) && date) {
         return new TimeScale(cols);
      }

      if(refs[0].isAggregateEnabled() || number || forceLinear) {
         return new LinearScale(cols);
      }

      // for measure scale, we do not apply time scale
      return new CategoricalScale(cols);
   }

   /**
    * Create the graph element for corresponding chart type, add to graph.
    * @param chartType the chart tyle.
    * @param name the variable name.
    */
   protected final void createElement(int chartType, String name) {
      createElement(chartType, name, null);
   }

   /**
    * Create the graph element for corresponding chart type, add to graph.
    * @param chartType the chart tyle.
    * @param name the variable name.
    * @param xname the xvariable name.
    */
   protected final void createElement(int chartType, String name, String xname) {
      createElement(chartType, new String[] {name}, xname);
   }

   /**
    * Create the graph element for corresponding chart type, add to graph.
    * @param chartType the chart style.
    * @param names the variable names.
    * @param xname the xvariable name.
    */
   protected final void createElement(int chartType, String[] names, String xname) {
      List alls = null;

      if(adata != null) {
         String[] anames = new String[names.length];

         for(int i = 0; i < anames.length; i++) {
            if(GraphTypes.isTreemap(chartType) || GraphTypes.isRelation(chartType)
               || GraphTypes.isRadar(chartType))
            {
               anames[i] = names[i];
            }
            else if(names[i] != null) {
               anames[i] = BrushDataSet.ALL_HEADER_PREFIX + names[i];
            }
         }

         alls = createElement0(chartType, anames, xname, true, null);
      }

      alls = createElement0(chartType, names, xname, false, alls);

      // set geometry max count. resolved once instead of per element: it only depends on
      // chartType, and a misconfigured graph.*.maxcount warns on each call.
      int mcount = GraphTypes.getGeomMaxCount(chartType);

      for(int i = 0; i < alls.size(); i++) {
         GraphElement elem = (GraphElement) alls.get(i);

         if(("true").equals(elem.getHint("_waterfall_"))) {
            continue;
         }

         elem.setHint(GraphElement.HINT_MAX_COUNT, mcount);
      }
   }

   /**
    * Get the default format.
    */
   protected Format getDefaultFormat(VisualFrame frame) {
      if(frame.getLegendSpec().getTextSpec().getFormat() != null) {
         return frame.getLegendSpec().getTextSpec().getFormat();
      }

      if(frame instanceof CompositeVisualFrame) {
         frame = ((CompositeVisualFrame) frame).getGuideFrame();
      }

      String fld = frame == null ? null : frame.getField();

      if(GraphTypes.isBoxplot(info.getRTChartType())) {
         fld = BoxDataSet.getBaseName(fld);
      }

      return getDefaultFormat(fld);
   }

   /**
    * If source setted format, then should use the source default format to replace the
    * default format of text field which created according to the field data type. To make
    * sure the format display in format pane keep same with the applied format in graph.
    *
    * @param bindable       the current chart bindable.
    * @param defaultFmt         the format which contains default format from source.
    * @param textformat         the text format of the text field which may contains a proper
    *                       default format which created when create the field.
    */
   protected void fixTextFieldDefaultFormat(ChartBindable bindable, Format defaultFmt,
                                       CompositeTextFormat textformat)
   {
      AestheticRef textField = bindable == null ? null : bindable.getTextField();

      if(bindable == null || textField == null ||
         defaultFmt == null && !XSchema.isDateType(textField.getDataRef().getDataType()) ||
         !textformat.getUserDefinedFormat().getFormat().isEmpty())
      {
         return;
      }

      TableFormat fmt = new TableFormat();
      fmt.setFormat(defaultFmt);
      textformat.getDefaultFormat().setFormat(new XFormatInfo(fmt.format, fmt.format_spec));
   }

   private Format getDefaultFormat(GraphElement elem) {
      String var = elem.getVarCount() == 0 ? null : elem.getVar(elem.getVarCount() - 1);
      Format fmt = getDefaultFormat(var);

      if(elem instanceof RelationElement) {
         var = ((RelationElement) elem).getSourceDim();
      }

      if(fmt == null) {
         fmt = getDefaultFormat(GraphUtil.getOriginalCol(var));
      }

      if(fmt == null && GraphTypes.isWaterfall(info.getRTChartType())) {
         fmt = getDefaultFormat(Tool.replace(var, SumDataSet.SUM_HEADER_PREFIX, ""));
      }

      if(fmt == null && GraphTypes.isBoxplot(info.getRTChartType())) {
         fmt = getDefaultFormat(BoxDataSet.getBaseName(var));
      }

      return fmt;
   }

   /**
    * Get the default format.
    */
   protected Format getDefaultFormat(String ...cols) {
      return GraphFormatUtil.getDefaultFormat(data, info, desc, cols);
   }

   // the chart's own colour frame, which applyBrushing puts last in its composite
   private static ColorFrame unbrushedFrame(ColorFrame frame) {
      if(frame instanceof CompositeColorFrame composite && composite.getFrameCount() > 0) {
         return (ColorFrame) composite.getFrame(composite.getFrameCount() - 1);
      }

      return frame;
   }

   // a frame with no colour field, which a modern pareto line replaces with its own colour
   private static boolean isStaticFrame(ColorFrame frame) {
      return frame instanceof StaticColorFrame || frame instanceof MultiMeasureColorFrame;
   }

   // the modern pareto line colour on a brushed chart: faded on a target's all-data layer
   private Color brushedParetoLineColor(boolean all) {
      Color line = desc.getPlotDescriptor().getParetoLineColor();

      if(!isBrusingTarget()) {
         return line;
      }

      return createBrushingTargetColorFrame(all, new StaticColorFrame(line)).getColor((Object) null);
   }

   /**
    * Get color frame for pareto chart.
    * @param names the measure name.
    * @return a color frame.
    */
   private StaticColorFrame getParetoColorFrame(String[] names, boolean all) {
      Color c = null;
      // a modern line takes its own colour, brushed or not; a classic one follows the bars
      boolean modernLine = vizContext.modern;

      if(names.length > 0) {
         ColorFrame pcolor = all ? acolor : getColorFrame(null);

         try {
            if(pcolor instanceof ColorValueColorFrame) {
               c = desc.getPlotDescriptor().getParetoLineColor();
            }
            else if(pcolor != null && (isBrusingTarget() || isBrushingSource())) {
               // a modern line keeps its own colour, receding on a target's all-data layer
               c = companionBrushing && isStaticFrame(unbrushedFrame(pcolor)) ?
                  brushedParetoLineColor(all) : pcolor.getColor(data, names[0], 0);
            }
            else if(modernLine &&
                    (pcolor instanceof StaticColorFrame || pcolor instanceof MultiMeasureColorFrame))
            {
               c = desc.getPlotDescriptor().getParetoLineColor();
            }
            else if(pcolor instanceof StaticColorFrame) {
               c = ((StaticColorFrame) pcolor).getColor();
            }
            else if(pcolor instanceof MultiMeasureColorFrame) {
               c = pcolor.getColor(names[0]);
            }
         }
         catch(Exception ex) {
            // ignore it for there might be no data
         }
      }

      if(c == null) {
         c = desc.getPlotDescriptor().getParetoLineColor();
      }

      return new StaticColorFrame(c);
   }

   /**
    * Maps a marker-shape name (from PlotDescriptor.getMarkerShape()) to the
    * corresponding GShape constant.  Returns FILLED_CIRCLE for null / unknown names.
    */
   private static GShape mapMarkerShape(String name) {
      switch(name == null ? "" : name.toLowerCase()) {
      case "square":   return GShape.FILLED_SQUARE;
      case "diamond":  return GShape.FILLED_DIAMOND;
      case "triangle": return GShape.FILLED_TRIANGLE;
      case "cross":    return GShape.CROSS;
      case "x":        return GShape.XSHAPE;
      case "star":     return GShape.STAR;
      case "circle":
      default:         return GShape.FILLED_CIRCLE;
      }
   }

   /**
    * Set hint for data set ranges.
    */
   private void setRangeHint(GraphElement elem, int chartType, boolean all) {
      DataSet vsdata = data;

      if(data instanceof TopDataSet) {
         vsdata = ((TopDataSet) data).getDataSet();
      }

      int allStart = 0;

      if(adata != null && data instanceof BrushDataSet) {
         BrushDataSet bset = (BrushDataSet) data;
         int from;
         int end;

         if(all) {
            from = bset.getDataSet(false).getRowCount();
            end = bset.getRowCount();
            allStart = from;
         }
         else {
            from = 0;
            end = bset.getDataSet(false).getRowCount();
         }

         vsdata = bset.getDataSet();

         if(elem instanceof LineElement) {
            elem.setHint("line.data.from", from);
            elem.setHint("line.data.to", end);
         }
      }

      // mixed binding, set the range of rows to use in each element to avoid
      // mixing values from other measure
      if(info.getRTFieldGroups().size() > 1) {
         GraphColumns subcols = getSubCols(elem);
         int[] rowRange = null;

         if(vsdata != null && !all) {
            rowRange = VSDataSet.getSubRange(vsdata, subcols);

            if(rowRange != null && rowRange.length == 2) {
               elem.setStartRow(rowRange[0]);
               elem.setEndRow(rowRange[1]);

               // this is needed in AbstractDataSet.getDataProjectedRowDateFromMySubs (46936).
               if(vsdata instanceof VSDataSet) {
                  ((VSDataSet) vsdata).addSubDataSet(new SubDataSet(vsdata, rowRange[0], rowRange[1]));
               }
            }
         }
         else if(adata != null && all) {
            // set brushed range too for _all_. (59409, 59426, 60601)
            rowRange = VSDataSet.getSubRange(adata, subcols.getBaseColumns());

            // only include data in ALL dataset. (60586)
            if(rowRange != null) {
               rowRange = new int[] { rowRange[0] + allStart, rowRange[1] + allStart };
               elem.setStartRow(rowRange[0]);
               elem.setEndRow(rowRange[1]);
            }
         }

         // pareto ranges are accummulative. (59234)
         if(rowRange != null && !GraphTypes.isPareto(chartType)) {
            for(String v : elem.getVars()) {
               Scale scale = scales.get(v);

               // set the rows for each measure for mixed stacking chart (some measures are
               // stacked and others aren't). (59174, 59426)
               if(scale instanceof LinearScale && ((LinearScale) scale).getScaleRange() != null) {
                  ((LinearScale) scale).getScaleRange().setMeasureRange(v, rowRange[0], rowRange[1]);

                  if(isSparkline()) {
                     ((LinearScale) scale).getScaleRange()
                        .setMeasureRange(SparklinePoint.PREFIX + v, rowRange[0], rowRange[1]);
                  }
               }
            }
         }

         if(adata instanceof VSDataSet) {
            DataSet data2 = adata;
            int[] range = ((VSDataSet) adata).getSubRange(subcols);

            if(range != null && (range[0] != 0 || range[1] >= 0)) {
               if(adata instanceof BrushDataSet) {
                  data2 = ((BrushDataSet) adata).getDataSet(true);
               }

               data2 = new SubDataSet(data2, range[0], range[1]);
               elem.setVisualDataSet(data2);
            }
         }
      }
   }

   /**
    * Get all the columns used in this element.
    */
   private GraphColumns getSubCols(GraphElement elem) {
      GraphColumns subcols = new GraphColumns();
      List<String> aggrs = Arrays.asList(elem.getVars());

      subcols.addAll(Arrays.asList(elem.getDims()));
      subcols.addAll(aggrs);

      for(VisualFrame frame : elem.getVisualFrames()) {
         if(frame instanceof MultiplexFrame) {
            for(String field : ((MultiplexFrame<?>) frame).getFields()) {
               subcols.add(field);
            }
         }
         else if(frame != null && frame.getField() != null) {
            subcols.add(frame.getField());
         }
      }

      // @by larryl, this shouldn't be necessary
      // group fields are not in element and needs to be added separately
      for(ChartRef ref : info.getGroupFields()) {
         if(isDimensionRef(ref)) {
            subcols.add(ref.getFullName());
         }
      }

      GraphColumns baseCols = subcols.getBaseColumns();

      // find the top-n specific for this element to ensure we get the
      // correct subset. another element may have the same dim/aggr without the top-n
      for(ChartRef ref : info.getBindingRefs(true)) {
         if(ref instanceof ChartDimensionRef) {
            subcols.setDimensionInfo((ChartDimensionRef) ref);
            continue;
         }

         // also check base columns for brushing. (59409)
         if(!subcols.contains(ref.getFullName()) && !baseCols.contains(ref.getFullName())) {
            continue;
         }

         ChartAggregateRef aggr = (ChartAggregateRef) ref;
         DataRef[] arefs = {
            aggr.getRTColorField(),
            aggr.getRTShapeField(),
            aggr.getRTSizeField(),
            aggr.getRTTextField()};

         for(DataRef aref : arefs) {
            if(aref instanceof ChartDimensionRef) {
               subcols.setDimensionInfo((ChartDimensionRef) aref);
            }
         }
      }

      ChartRef ref = info.getPathField();

      if(isDimensionRef(ref)) {
         subcols.add(ref.getFullName());
      }

      return subcols;
   }

   /**
    * The columns that identify one Gantt bar segment: the dimensions (the task) and the
    * Start and End fields the bar element plots, and the Baseline Start and End fields each
    * bar carries when both are bound (rows that differ in a baseline are separate bars).
    * @param names the gantt fields [start, end, milestone, progress, baselineStart,
    *              baselineEnd], ALL-prefixed for the element that plots the unbrushed data.
    */
   private String[] getGanttSegmentKeys(String[] names) {
      List<String> keys = new ArrayList<>(xdims);
      keys.addAll(getGanttTaskDims());

      for(int i = 0; i < Math.min(2, names.length); i++) {
         if(names[i] != null) {
            keys.add(names[i]);
         }
      }

      if(isGanttBaselineBound(names)) {
         keys.add(names[4]);
         keys.add(names[5]);
      }

      return keys.toArray(new String[0]);
   }

   // check if both the Baseline Start and End are bound in the gantt fields
   // [start, end, milestone, progress, baselineStart, baselineEnd]
   private static boolean isGanttBaselineBound(String[] names) {
      return names.length > 5 && names[4] != null && names[5] != null;
   }

   /**
    * The columns that belong to the milestone, which rows of one bar segment may differ in: the
    * milestone field and the fields of the milestone's own Shape, Size, Text and Color (the
    * color only when it is not the bars' color). A lone bound baseline slot (Baseline Start
    * or End without the other) draws nothing, so rows may differ in it too, and in the link
    * columns (a row per link). The point is null when no milestone is bound.
    */
   private Set<String> getGanttMilestoneColumns(GraphElement bar, PointElement point,
                                                String[] names)
   {
      Set<String> cols = new HashSet<>();

      if(names.length > 2 && names[2] != null) {
         cols.add(names[2]);
      }

      if(!isGanttBaselineBound(names)) {
         for(int i = 4; i < Math.min(6, names.length); i++) {
            if(names[i] != null) {
               cols.add(names[i]);
            }
         }
      }

      if(point != null) {
         VisualFrame[] frames = { point.getShapeFrame(), point.getSizeFrame(), point.getTextFrame() };

         for(VisualFrame frame : frames) {
            if(frame != null && frame.getField() != null) {
               cols.add(frame.getField());
            }
         }

         VisualFrame pointColor = point.getColorFrame();
         VisualFrame barColor = bar.getColorFrame();
         String field = pointColor == null ? null : pointColor.getField();

         if(field != null && (barColor == null || !field.equals(barColor.getField()))) {
            cols.add(field);
         }
      }

      // the brushed copies of the columns
      for(String col : new ArrayList<>(cols)) {
         cols.add(ElementVO.ALL_PREFIX + col);
      }

      cols.addAll(getGanttLinkColumns(names));
      return cols;
   }

   /**
    * The link columns (Predecessor, Link Type and Lag) and their brushed copies, which the rows
    * of one task differ in: joined to its links, a task has a row per link. The Task ID is part
    * of the task. The brushed pass prefixes every gantt name, but the brush data prefixes only
    * measures: a link field is a dimension and keeps its own header there, so the name without
    * the prefix is in the set too.
    * @param names the gantt fields, [.., taskId, predecessor, linkType, lag] at 6 to 9,
    *              ALL-prefixed for the element that plots the unbrushed data.
    */
   private static Set<String> getGanttLinkColumns(String[] names) {
      Set<String> cols = new HashSet<>();

      for(int i = 7; i < Math.min(10, names.length); i++) {
         if(names[i] != null) {
            String name = names[i].startsWith(ElementVO.ALL_PREFIX)
               ? names[i].substring(ElementVO.ALL_PREFIX.length()) : names[i];
            cols.add(name);
            cols.add(ElementVO.ALL_PREFIX + name);
            cols.add(ElementVO.ALL_PREFIX + ElementVO.ALL_PREFIX + name);
         }
      }

      return cols;
   }

   // check if any of the link fields (Task ID, Predecessor, Link Type, Lag) is bound in the
   // gantt fields, at 6 to 9
   private static boolean isGanttLinkBound(String[] names) {
      for(int i = 6; i < Math.min(10, names.length); i++) {
         if(names[i] != null) {
            return true;
         }
      }

      return false;
   }

   /**
    * Check if this is a modern Gantt with a milestone field, which createElement0 draws as a bar
    * element and a milestone point element. The classic look keeps its frames and legends.
    */
   private boolean isGanttMilestoneChart(int chartType) {
      return vizContext.modern && GraphTypes.isGantt(chartType) && info instanceof GanttChartInfo &&
         ((GanttChartInfo) info).getRTMilestoneField() instanceof ChartAggregateRef;
   }

   /**
    * Check if a Gantt draws a collapsed level: the data has the summary rows, which the bar
    * element draws in place of the task bars.
    */
   protected boolean isGanttSummary() {
      return false;
   }

   /**
    * The Y dimensions that key a Gantt task: every level, those a collapse hides included.
    */
   protected List<String> getGanttTaskDims() {
      return ydims;
   }

   /**
    * Check if the element is the bars of a Gantt with a milestone. Shape and Text are scoped to
    * the milestone there, so the bars take neither.
    */
   private boolean isGanttMilestoneBar(GraphElement elem, int chartType) {
      return elem instanceof IntervalElement && isGanttMilestoneChart(chartType);
   }

   /**
    * Scope the colors of a Gantt with a milestone. The bars keep a color field only if it has
    * one value per bar (the task, or a status of the task); a field that changes from milestone
    * to milestone colors the milestones only. The generic per-measure colors (the "Measures"
    * legend) of the bars become a fixed color; a milestone with no color field gets one legend
    * entry, its diamond and its name, so the legend shows only the fields the author bound
    * plus what the diamond stands for.
    * @param names the gantt fields [start, end, milestone, progress, baselineStart,
    *              baselineEnd].
    */
   private void scopeGanttColors(GraphElement elem, String[] names) {
      ColorFrame color = elem.getColorFrame();

      if(elem instanceof IntervalElement) {
         if(color instanceof MultiMeasureColorFrame ||
            color != null && color.getField() != null && !isGanttBarLevel(color.getField(), names))
         {
            elem.setColorFrame(getGanttStaticColor(elem, color));
         }
      }
      else if(isGanttMilestone(elem) && color instanceof MultiMeasureColorFrame) {
         elem.setColorFrame(getGanttMilestoneEntry(elem, color));
      }
   }

   private static boolean isGanttMilestone(GraphElement elem) {
      return elem instanceof PointElement &&
         "true".equals(elem.getHint(PointElement.HINT_GANTT_MILESTONE));
   }

   /**
    * A one-entry legend for a milestone with no color field: the entry is keyed by the
    * milestone's measure (so ColorLegend draws it with the milestone's shape) and labelled
    * with the milestone's name.
    */
   private ColorFrame getGanttMilestoneEntry(GraphElement elem, ColorFrame color) {
      String var = elem.getVarCount() > 0 ? elem.getVar(0) : null;

      if(var == null) {
         return getGanttStaticColor(elem, color);
      }

      // the color the milestone was drawn with, brightness included
      Color fill = color.getColor(GraphUtil.getOriginalCol(var));
      MultiMeasureColorFrame entry =
         new MultiMeasureColorFrame(true, new String[] { var }, new Color[] { fill });
      ChartRef ref = info.getFieldByName(GraphUtil.getOriginalCol(var), true);
      String caption = ref != null ? GraphUtil.getCaption(ref) : var;
      DefaultTextFrame labels = new DefaultTextFrame();

      labels.setText(var, caption);
      entry.getLegendSpec().setTextFrame(labels);
      entry.getLegendSpec().setTitle(caption);
      entry.getLegendSpec().setTitleVisible(false);
      return entry;
   }

   /**
    * Initialize the milestone's bound categorical frames (shape, size, and color unless the bars
    * share its color field) with the rows that have a milestone, so a row without one adds no
    * legend entry. Called once all the element's frames are set.
    * @param names the gantt fields [start, end, milestone, progress, baselineStart,
    *              baselineEnd].
    */
   private void initGanttMilestoneFrames(GraphElement elem, String[] names) {
      if(!isGanttMilestone(elem)) {
         return;
      }

      DataSet rows = getGanttMilestoneRows(elem);

      if(rows == null) {
         return;
      }

      ColorFrame color = elem.getColorFrame();

      // the bars use every row of a shared color field, and its colors must match theirs
      if(color != null && !Objects.equals(color.getField(), getGanttBarColorField(names))) {
         initWithRows(color, rows);
      }

      initWithRows(elem.getShapeFrame(), rows);
      initWithRows(elem.getSizeFrame(), rows);
   }

   private static void initWithRows(VisualFrame frame, DataSet rows) {
      // a linear frame lists no per-row entries, and a frame with no field none at all
      if(frame instanceof CategoricalFrame && frame.getField() != null) {
         frame.init(rows);
      }
   }

   /**
    * The field the Gantt bars are colored by, or null if they take a fixed color.
    */
   private String getGanttBarColorField(String[] names) {
      VisualFrame frame = names.length > 0 && names[0] != null ?
         cvisitor.getMeasureFrame(names[0]) : null;

      if(frame == null) {
         frame = cvisitor.getFrame();
      }

      String field = frame == null ? null : frame.getField();
      return field != null && isGanttBarLevel(field, names) ? field : null;
   }

   /**
    * Check if the Text of a Gantt bar is a field that has one value for each bar (e.g. the task
    * number), so every bar can be labeled with it. A field that changes from milestone to
    * milestone labels the milestones only.
    */
   private boolean isGanttBarText(GraphElement elem, String[] names) {
      if(names == null) {
         return false;
      }

      TextFrame frame = getTextFrame(elem);
      String field = frame == null ? null : frame.getField();
      return field != null && isGanttBarLevel(field, names);
   }

   /**
    * Check if the column has one value for each Gantt bar, i.e. for each task, Start and End.
    * Read over the task rows by every level, so a collapsed level answers as the expanded one.
    */
   private boolean isGanttBarLevel(String field, String[] names) {
      int col = data.indexOfHeader(field);

      if(col < 0) {
         return true;
      }

      int[] keys = Arrays.stream(getGanttSegmentKeys(names))
         .mapToInt(key -> data.indexOfHeader(key)).toArray();
      Map<List<Object>, Object> values = new HashMap<>();

      for(int r = 0; r < data.getRowCount(); r++) {
         // a summary row of a collapsed level is not a task
         if(GanttSummaryDataSet.isSummary(data, r)) {
            continue;
         }

         List<Object> key = new ArrayList<>(keys.length);

         for(int k : keys) {
            key.add(k < 0 ? null : data.getData(k, r));
         }

         Object value = data.getData(col, r);

         if(values.containsKey(key)) {
            if(!Objects.equals(values.get(key), value)) {
               return false;
            }
         }
         else {
            values.put(key, value);
         }
      }

      return true;
   }

   /**
    * The fixed color a Gantt element takes in place of the color frame: the element's own
    * measure color (as it was drawn with the per-measure frame), or the measure's static color.
    */
   private ColorFrame getGanttStaticColor(GraphElement elem, ColorFrame color) {
      String var = elem.getVarCount() > 0 ? GraphUtil.getOriginalCol(elem.getVar(0)) : null;

      if(var != null && color instanceof MultiMeasureColorFrame &&
         ((MultiMeasureColorFrame) color).getMeasures().contains(var))
      {
         // includes the brightness set for the element
         return new StaticColorFrame(color.getColor(var));
      }

      ChartRef ref = var == null ? null : info.getFieldByName(var, true);
      ColorFrame measure = ref instanceof ChartAggregateRef ?
         ((ChartAggregateRef) ref).getColorFrame() : null;

      return measure instanceof StaticColorFrame ? (ColorFrame) measure.clone()
         : new StaticColorFrame();
   }

   /**
    * The rows that have a milestone, or null if every row has one (or the column is unknown).
    */
   private DataSet getGanttMilestoneRows(GraphElement elem) {
      String var = elem.getVarCount() > 0 ? elem.getVar(0) : null;
      DataSet data0 = data;
      int col = var == null ? -1 : data0.indexOfHeader(var);

      if(col < 0) {
         return null;
      }

      int[] rows = java.util.stream.IntStream.range(0, data0.getRowCount())
         .filter(r -> data0.getData(col, r) != null).toArray();

      return rows.length < data0.getRowCount() ? new SubDataSet(data0, rows) : null;
   }

   /**
    * Create the graph element for corresponding chart type, add to graph.
    * @param chartType the chart style.
    * @param names the variable names.
    * @param xname the xvariable name.
    */
   private List<GraphElement> createElement0(int chartType, String[] names, String xname,
                                             boolean all, List<GraphElement> alls)
   {
      List<GraphElement> elements = new ArrayList<>();
      boolean showPoint = false;
      // the dependency arrows of a Gantt, added after the other elements
      LinkElement ganttLinks = null;

      if(GraphTypes.isPoint(chartType)) {
         if(GraphTypeUtil.isHeatMap(info)) {
            PolygonElement poly = new PolygonElement();

            poly.setShapeFrame(new StaticShapeFrame(GShape.FILLED_SQUARE));
            poly.setSizeFrame(null);
            elements.add(poly);
         }
         else {
            PointElement point = new PointElement();
            LineElement line = null;

            if(desc.getPlotDescriptor().isPointLine() &&
               !GraphTypeUtil.isWordCloud(info) &&
               // map only supports pointLine if path is bound
               !(info instanceof MapInfo))
            {
               line = new LineElement();
               showPoint = true;

               line.setFillLineStyle(desc.getPlotDescriptor().isFillGapWithDash()
                                        ? GraphConstants.DASH_LINE : 0);
               line.setHint("_show_point_", "true");
               line.setStackGroup(!desc.getPlotDescriptor().isOneLine());
               elements.add(line);

               // make sure the point is on top and not seen through to line
               point.setHint(GraphElement.HINT_ALPHA, 1);
               point.setHint(GraphElement.HINT_SHINE, "false");

               String markerShape = desc.getPlotDescriptor().getMarkerShape();
               int markerSize = desc.getPlotDescriptor().getMarkerSize();

               if(markerShape != null) {
                  point.setShapeFrame(new StaticShapeFrame(mapMarkerShape(markerShape)));
               }

               if(markerSize > 0) {
                  point.setSizeFrame(new StaticSizeFrame(markerSize));
               }
            }
            // optimization, not need to sort scatter plot.
            // if point on map, more important to make the smaller point on top of larger one
            // since ordering on a map doesn't matter.
            else if(GraphTypeUtil.isScatterMatrix(info) || GraphTypes.isGeo(info.getChartType())) {
               point.setSortData(false);
            }

            if(GraphTypes.isStack(chartType)) {
               point.setStackGroup(true);
               // stacking of dot plot is not done by value
               point.setStackValue(!fake);

               if(line != null) {
                  line.setCollisionModifier(GraphElement.MOVE_STACK);
                  point.setCollisionModifier(GraphElement.MOVE_NONE);
               }
            }

            elements.add(point);
         }
      }
      else if(GraphTypes.isPolygon(chartType)) {
         PolygonElement poly = new PolygonElement();
         Color bcolor = GraphUtil.getMapBorderColor();

         // @by ankitmathur, For feature1413298224057, add a new property
         // "map.border.color" to allow the Administrator to specify the color
         // of the border for the Map.
         if(bcolor != null) {
            poly.setBorderColor(bcolor);
         }

         poly.setHint(GraphElement.HINT_CLIP, "true");
         elements.add(poly);
      }
      else if(GraphTypes.isArea(chartType)) {
         AreaElement area = new AreaElement();
         area.setStackGroup(true);

         if(chartType == CHART_STEP_AREA || chartType == CHART_STEP_AREA_STACK) {
            area.setType(LineElement.Type.STEP);
         }
         else if(desc.getPlotDescriptor().isSmoothLines()) {
            area.setType(LineElement.Type.CURVED);
         }

         elements.add(area);

         String markerShape = desc.getPlotDescriptor().getMarkerShape();
         int markerSize = desc.getPlotDescriptor().getMarkerSize();

         // the point line flag alone adds no points to an area chart, it may be left over from
         // a line or point chart (#84841). only an explicitly chosen marker does.
         if(desc.getPlotDescriptor().isPointLine() && (markerShape != null || markerSize > 0)) {
            PointElement point = new PointElement();
            point.setShapeFrame(new StaticShapeFrame(mapMarkerShape(markerShape)));

            if(markerSize > 0) {
               point.setSizeFrame(new StaticSizeFrame(markerSize));
            }

            point.setHint("_show_point_", "true");
            point.setHint(GraphElement.HINT_ALPHA, 1);
            point.setHint(GraphElement.HINT_SHINE, "false");

            // stack the values as the area does, so the points are on the area edges
            if(GraphTypes.isStack(chartType)) {
               point.setCollisionModifier(GraphElement.MOVE_NONE);
               point.setStackGroup(true);
               point.setStackValue(true);
            }

            elements.add(point);
         }
      }
      else if(GraphTypes.isLine(chartType)) {
         LineElement line = new LineElement();
         ChartRef path = info.getRTPathField();

         if(chartType == CHART_STEP || chartType == CHART_STEP_STACK) {
            line.setType(LineElement.Type.STEP);
         }
         else if(chartType == CHART_JUMP) {
            line.setType(LineElement.Type.JUMP);
         }
         else if(desc.getPlotDescriptor().isSmoothLines()) {
            line.setType(LineElement.Type.CURVED);
         }

         line.setFillLineStyle(desc.getPlotDescriptor().isFillGapWithDash()
                                  ? GraphConstants.DASH_LINE : 0);
         line.setStackGroup(true);

         // the brushing layer of all data stays unfilled
         if(vizContext.modern && !all) {
            setSeriesFill(line);
         }

         if(path != null && info.supportsPathField()) {
            line.setSortFields(path.getFullName());
         }

         elements.add(line);

         if(isSparkline() && !all) {
            PointElement lastp = new PointElement();

            lastp.setShapeFrame(new StaticShapeFrame(GShape.FILLED_CIRCLE));
            lastp.setSizeFrame(new StaticSizeFrame(0));
            lastp.setHint("_sparkline_point_", "true");

            if(getColorFrame(line) instanceof CategoricalColorFrame) {
               // use red dot as default
               lastp.setColorFrame(new StaticColorFrame(SOFT_RED));
            }
            else {
               // use the highlight/linear color as line
               lastp.setColorFrame(getColorFrame(line));
            }

            if(GraphTypes.isStack(chartType)) {
               lastp.setCollisionModifier(desc.getPlotDescriptor().isPointLine() ?
                  GraphElement.MOVE_NONE : GraphElement.STACK_SYMMETRIC);
               lastp.setStackGroup(true);
               lastp.setStackValue(true);
            }

            elements.add(lastp);
         }

         if((desc.getPlotDescriptor().isPointLine() && dateComparison == null) || dateComparison != null) {
            PointElement point = new PointElement();
            showPoint = true;

            if(path != null && info.supportsPathField()) {
               point.setSortFields(path.getFullName());
            }

            // for date comparison, line uses same color as bar and will 'disappear' into
            // the bar. add point so the change value is visible.
            if(dateComparison != null) {
               point.setShapeFrame(new StaticShapeFrame(GShape.FILLED_CIRCLE));
               point.setSizeFrame(new StaticSizeFrame(1));
            }

            point.setShapeFrame(new StaticShapeFrame(GShape.FILLED_CIRCLE));

            if(desc.getPlotDescriptor().isPointLine()) {
               String markerShape = desc.getPlotDescriptor().getMarkerShape();
               int markerSize = desc.getPlotDescriptor().getMarkerSize();

               if(markerShape != null) {
                  point.setShapeFrame(new StaticShapeFrame(mapMarkerShape(markerShape)));
               }

               if(markerSize > 0) {
                  point.setSizeFrame(new StaticSizeFrame(markerSize));
               }
            }

            point.setHint("_show_point_", "true");
            // make sure the point is on top and not seen through to line
            point.setHint(GraphElement.HINT_ALPHA, 1);
            point.setHint(GraphElement.HINT_SHINE, "false");

            // stacking and path not supported by point. (52248)
            if(GraphTypes.isStack(chartType) && info.getRTPathField() == null) {
               point.setCollisionModifier(GraphElement.MOVE_NONE);
               point.setStackGroup(true);
               point.setStackValue(true);
            }

            elements.add(point);
         }
      }
      else if(GraphTypes.isPareto(chartType)) {
         LineElement line = new LineElement();
         IntervalElement bar = new IntervalElement();

         line.setHint("editable", "false");
         line.setHint("_pareto_", "true");
         line.setCollisionModifier(GraphElement.STACK_SYMMETRIC);
         line.setColorFrame(getParetoColorFrame(names, all));

         if(vizContext.modern) {
            line.setSizeFrame(new StaticSizeFrame(2));
         }

         line.setStackNegative(false);
         line.setStackGroup(false);
         bar.setCollisionModifier(GraphElement.STACK_SYMMETRIC);
         bar.setStackGroup(true);
         bar.setCornerRadius(desc.getPlotDescriptor().getBarCornerRadius());
         bar.setRoundAllCorners(desc.getPlotDescriptor().isBarRoundAllCorners());

         elements.add(bar);
         elements.add(line);
      }
      else if(GraphTypes.isStock(chartType)) {
         elements.add(new SchemaElement(new StockPainter()));
      }
      else if(GraphTypes.isCandle(chartType)) {
         elements.add(new SchemaElement(new CandlePainter()));
      }
      else if(GraphTypes.isBoxplot(chartType)) {
         PointElement outlier = new PointElement();
         outlier.setSizeFrame(new StaticSizeFrame(1));
         outlier.setShapeFrame(new StaticShapeFrame(GShape.FILLED_CIRCLE));
         // Tag the outliers so the SVG entrance animation fades them in together with their
         // box/whisker (both share the same grouping dims in BoxDataSet). (75643)
         outlier.setHint(PointElement.HINT_BOXPLOT_OUTLIER, "true");

         SchemaElement box = new SchemaElement(new BoxPainter());
         // a marked box plot dodges its boxes in legend order
         box.setSeriesInLegendOrder(vizContext.modern);
         elements.add(box);
         elements.add(outlier);
      }
      else if(GraphTypes.isWaterfall(chartType)) {
         IntervalElement bar = new IntervalElement();
         IntervalElement sumBar = new IntervalElement();

         // Mark both elements as waterfall so bridge lines (a waterfall-only feature
         // enabled via the shared setBridgeLine script API) render for these bars but
         // not for regular bar charts, which use IntervalElement too. (75628)
         bar.setWaterfall(true);
         sumBar.setWaterfall(true);

         bar.setCollisionModifier(GraphElement.STACK_SYMMETRIC);
         bar.setStackNegative(false);
         bar.setStackGroup(false);
         boolean stacked = Arrays.stream(info.getAestheticRefs(true))
            .anyMatch(a -> a != null && a.getDataRef() instanceof ChartDimensionRef);

         bar.setVisualStacked(stacked);
         sumBar.setHint("editable", "false");
         sumBar.setHint("_waterfall_", "true");

         // Intermediate bars float on prior totals (no zero anchor) — always round all corners.
         // sumBar mirrors the same treatment for visual consistency.
         double r = desc.getPlotDescriptor().getBarCornerRadius();
         bar.setCornerRadius(r);
         bar.setRoundAllCorners(true);
         sumBar.setCornerRadius(r);
         sumBar.setRoundAllCorners(true);

         elements.add(bar);
         elements.add(sumBar);
      }
      else if(GraphTypes.isRadar(chartType)) {
         LineElement elem;

         if(chartType == GraphTypes.CHART_RADAR) {
            elem = new LineElement();
            elem.setClosed(true);
            elem.setFillLineStyle(desc.getPlotDescriptor().isFillGapWithDash()
                                     ? GraphConstants.DASH_LINE : 0);

            if(vizContext.modern && !all) {
               setSeriesFill(elem);
            }

            if(desc.getPlotDescriptor().isPointLine()) {
               PointElement point = new PointElement();
               String markerShape = desc.getPlotDescriptor().getMarkerShape();
               int markerSize = desc.getPlotDescriptor().getMarkerSize();

               if(markerShape != null) {
                  point.setShapeFrame(new StaticShapeFrame(mapMarkerShape(markerShape)));
               }

               if(markerSize > 0) {
                  point.setSizeFrame(new StaticSizeFrame(markerSize));
               }

               point.setHint("_show_point_", "true");
               // make sure the point is on top and not seen through to line
               point.setHint(GraphElement.HINT_ALPHA, 1);
               point.setHint(GraphElement.HINT_SHINE, "false");

               elements.add(point);
            }
         }
         else {
            elem = new AreaElement();
            elem.setClosed(true);
         }

         if(GraphTypes.isRadarOne(info)) {
            elem.setStackGroup(true);
            elem.setLineGroup(LineElement.LineGroup.AESTHETIC);
         }

         elements.add(elem);
      }
      else if(GraphTypes.isTreemap(chartType)) {
         TreemapElement elem = new TreemapElement();

         switch(chartType) {
         case CHART_SUNBURST:
            elem.setMapType(TreemapElement.Type.SUNBURST);
            break;
         case CHART_TREEMAP:
            elem.setMapType(TreemapElement.Type.TREEMAP);
            break;
         case CHART_CIRCLE_PACKING:
            elem.setMapType(TreemapElement.Type.CIRCLE);

            Color borderColor = desc.getPlotDescriptor().getBorderColor();

            if(!GDefaults.DEFAULT_LINE_COLOR.equals(borderColor) && borderColor != null) {
               elem.setBorderColor(borderColor);
            }

            break;
         case CHART_ICICLE:
            elem.setMapType(TreemapElement.Type.ICICLE);
            break;
         }

         elements.add(elem);
      }
      else if(GraphTypes.isRelation(chartType)) {
         RelationElement elem = new RelationElement();
         elem.setNodeWidth(5);
         elem.setNodeHeight(5);
         elem.setLabelPlacement(GraphConstants.TOP);

         switch(chartType) {
         case CHART_TREE:
            elem.setAlgorithm(RelationElement.Algorithm.COMPACT_TREE);
            elem.setNodeWidth(40);
            elem.setNodeHeight(30);
            elem.setLabelPlacement(GraphConstants.CENTER);
            break;
         case CHART_NETWORK:
            elem.setAlgorithm(RelationElement.Algorithm.ORGANIC);
           break;
         case CHART_CIRCULAR:
            elem.setAlgorithm(RelationElement.Algorithm.CIRCLE);
            // PlotDescriptor.smoothLines is reused here as the chord-curve toggle for
            // CIRCULAR; the element-side flag is smoothEdges (bends edges, not lines).
            elem.setSmoothEdges(desc.getPlotDescriptor().isSmoothLines());
            elem.addShapeBorder(GShape.CIRCLE, vizContext.modern ?
               VSChartChromeDefaults.gridlineColor(vizContext) : Color.LIGHT_GRAY,
               GLine.MEDIUM_DASH);
            break;
         }

         AbstractChartInfo ainfo = info instanceof AbstractChartInfo a ? a : null;
         elem.setWidthRatio(getRelationRatio(
            info.isWidthResized(), info.getUnitWidthRatio(),
            ainfo != null ? ainfo.getUnitWidthRatioPercent() : 0));
         elem.setHeightRatio(getRelationRatio(
            info.isHeightResized(), info.getUnitHeightRatio(),
            ainfo != null ? ainfo.getUnitHeightRatioPercent() : 0));
         elements.add(elem);
      }
      else if(GraphTypes.isMekko(chartType)) {
         elements.add(new MekkoElement());
      }
      else if(GraphTypes.isGantt(chartType)) {
         // a collapsed level: the bar element draws the summary rows, not the task bars
         boolean summary = isGanttSummary();
         IntervalElement elem = new IntervalElement();
         elem.setLabelPlacement(GraphConstants.CENTER);
         elem.setCornerRadius(desc.getPlotDescriptor().getBarCornerRadius());
         // Gantt bars span between two value endpoints (start/end), so always round all corners.
         elem.setRoundAllCorners(true);
         // a zero-duration row (Start = End) draws a thin tick along the time axis, not nothing.
         // the zero height is in logic units (1/1000 of the plot)
         elem.setZeroHeight(1);

         // the min step floors the zero-duration tick at 2 screen px
         if(vizContext.modern) {
            elem.setMinStepPx(2);

            // [start, end, milestone, progress]: each bar carries its row's progress. the
            // brushed pass names the 'all' column
            if(names.length > 3 && names[3] != null) {
               elem.setProgressVar(names[3]);
            }

            // [.., baselineStart, baselineEnd]: each bar carries its row's two baseline
            // dates, only when both are bound
            if(names.length > 5 && names[4] != null && names[5] != null) {
               GanttChartInfo ginfo = (GanttChartInfo) info;
               elem.setBaselineVars(names[4], names[5]);
               elem.setBaselineColor(ginfo.getBaselineColor());
               elem.setBaselineFollowsBar(ginfo.isBaselineFollowsBar());
            }
         }

         // a plain neutral bar, labelled with its task count past its end
         if(summary) {
            elem.setSummary(true);
            elem.setSummaryColor(new Color(vizContext.dark ? 0xB8C2D1 : 0x3D4A5E));
            elem.setGraphDataSelector(new GanttSummaryLevels.RowSelector(true));
            elem.setTextFrame(new DefaultTextFrame(GanttSummaryDataSet.LABEL_COLUMN));
            elem.setLabelPlacement(GraphConstants.RIGHT);
         }

         elements.add(elem);

         boolean hasMilestone =
            ((GanttChartInfo) info).getRTMilestoneField() instanceof ChartAggregateRef;
         // joined to its links, a task has a row per link
         boolean links = vizContext.modern && isGanttLinkBound(names);
         PointElement[] pointRef = new PointElement[1];
         // [.., taskId, predecessor, linkType, lag]: arrows between the tasks' bars, when both
         // Task ID and Predecessor are bound and the tasks are drawn (not a collapsed level).
         // the link fields are dimensions, so the brushed pass's data keeps their own names
         String taskVar = vizContext.modern && !summary && names.length > 7 &&
            names[6] != null && names[7] != null ? ElementVO.getBaseName(names[6]) : null;

         // every bar (of either pass) carries its task id, the arrows find the bars by it
         if(taskVar != null) {
            elem.setTaskVar(taskVar);

            // made once, from the pass that plots the chart's own data
            if(!all) {
               ganttLinks = new LinkElement(taskVar, ElementVO.getBaseName(names[7]),
                  names.length > 8 ? ElementVO.getBaseName(names[8]) : null,
                  names.length > 9 ? ElementVO.getBaseName(names[9]) : null);
               ganttLinks.setLinkColor(new Color(vizContext.dark ? 0x9AA5B5 : 0x5D6879));

               // the critical path of the tasks, with the Start and End the bars plot. a
               // brushed chart is drawn as it is without the option
               if(adata == null && ((GanttChartInfo) info).isShowCriticalPath()) {
                  boolean dark = vizContext.dark;
                  Color critical = new Color(dark ? 0xFF5C5F : 0xE5383B);
                  GanttCriticalPathRows.Columns cols = new GanttCriticalPathRows.Columns(
                     taskVar, ElementVO.getBaseName(names[7]),
                     names.length > 8 ? ElementVO.getBaseName(names[8]) : null,
                     names.length > 9 ? ElementVO.getBaseName(names[9]) : null,
                     names[0], names[1]);
                  elem.setCriticalPath(cols, critical, new Color(dark ? 0xFFB3B5 : 0xA61E22),
                                       new Color(dark ? 0x4D5F7D : 0x9DB2CC),
                                       new Color(dark ? 0x7188AB : 0x7890AD),
                                       new Color(dark ? 0x7488A6 : 0x8A97AA));
                  ganttLinks.setCriticalPath(cols, critical);
               }
            }
         }

         // a task has a row per milestone (and per link), each repeating its Start and End:
         // draw one bar per (task, Start, End) and leave every row to the milestone points. a
         // Start = End row with a milestone value is the diamond only, and a blank End has
         // no bar, so neither takes a sub-lane that pushes the task's bar off its line. a
         // classic dashboard keeps every row: rows of one task and span that differ in a
         // color field stack as separate bars there
         // a repeat is a row that differs from another only in the milestone or the link, so
         // a plan and an actual bar of one task (a color field, or other dimensions) both draw
         // a row with no bar and both baseline values is kept for its strip. a task and its
         // baseline are keyed by the element's dimensions, as the element itself keys them
         if(vizContext.modern && !summary && (hasMilestone || links)) {
            boolean baseline = isGanttBaselineBound(names);
            elem.setGraphDataSelector(new GanttSegmentSelector(
               () -> getGanttMilestoneColumns(elem, pointRef[0], names),
               names.length > 0 ? names[0] : null,
               names.length > 1 ? names[1] : null, names.length > 2 ? names[2] : null,
               baseline ? names[4] : null, baseline ? names[5] : null,
               () -> Arrays.asList(elem.getDims())));
         }

         if(hasMilestone) {
            ChartAggregateRef milestone =
               (ChartAggregateRef) ((GanttChartInfo) info).getRTMilestoneField();
            ShapeFrame frame = milestone.getShapeFrame();

            if(frame == null) {
               frame = new StaticShapeFrame(GShape.FILLED_DIAMOND);
            }

            PointElement point = new PointElement();
            point.setShapeFrame(frame);
            point.setHint(PointElement.HINT_GANTT_MILESTONE, "true");
            // a task with no bar links at its milestone
            point.setTaskVar(taskVar);
            // the marker size the author binds does not change the rows or the bars, whose size
            // is bound on its own
            point.setHint(PointElement.HINT_GANTT_MILESTONE_LAYOUT_SIZE,
                          vizContext.modern ? ModernMarkSizes.staticSize(chartType, false, 9) : 9);
            pointRef[0] = point;

            // the diamond is drawn on top of the bar; a white outline keeps the bar's edge
            // visible beside a milestone on the bar's start or end date
            if(vizContext.modern) {
               point.setOutlineColor(Color.WHITE);
               // the labels go above the diamond; close ones are staggered on two levels and
               // one that still collides is hidden (its tooltip stays), see PointVO
               point.setLabelPlacement(GraphConstants.TOP);
               point.setHint(PointElement.HINT_GANTT_MILESTONE_LABEL_LEVELS, "true");
            }

            // the rows of a milestone that differ only in the link (a row per link) draw one
            // diamond. every column else is kept, so the start, end and milestone rules of the
            // bar's selector do not apply here
            GanttSegmentSelector linkRows = links
               ? new GanttSegmentSelector(() -> getGanttLinkColumns(names), null, null, null)
               : null;

            // the task rows' milestones draw on their parent's row, unless switched off
            if(summary) {
               point.setGraphDataSelector(new GanttSummaryLevels.RowSelector(false, linkRows));
            }
            else if(linkRows != null) {
               point.setGraphDataSelector(linkRows);
            }

            if(!summary || GanttSummaryLevels.isMilestonesInSummary()) {
               elements.add(point);
            }
         }
      }
      else if(fake && !GraphTypes.isBar(chartType) && !GraphTypes.isPie(chartType)) {
         elements.add(new PointElement());
      }
      else if(GraphTypes.isFunnel(chartType)) {
         IntervalElement elem = new IntervalElement();
         elem.setCollisionModifier(GraphElement.MOVE_MIDDLE | GraphElement.MOVE_CENTER |
                                   GraphElement.MOVE_STACK);
         elem.setLabelPlacement(GraphConstants.CENTER);
         elem.setStackGroup(true);
         elements.add(elem);
      }
      else if(GraphTypes.isInterval(chartType)) {
         IntervalElement elem = new IntervalElement();
         elem.setZeroHeight(1);
         elem.setCornerRadius(desc.getPlotDescriptor().getBarCornerRadius());
         // Both ends are value ends (no fixed zero anchor), so always round all corners.
         elem.setRoundAllCorners(true);
         elements.add(elem);
      }
      else if(GraphTypes.isScatteredContour(chartType)) {
         elements.add(new PointElement());
      }
      else {
         IntervalElement element = new IntervalElement();

         if(!GraphTypes.isStack(chartType)) {
            element.setStackNegative(false);
         }

         element.setCornerRadius(desc.getPlotDescriptor().getBarCornerRadius());
         element.setRoundAllCorners(desc.getPlotDescriptor().isBarRoundAllCorners());
         elements.add(element);
      }

      for(int i = 0; i < elements.size(); i++) {
         GraphElement elem = elements.get(i);

         initElement(elem, chartType, names, xname, all);
         setRangeHint(elem, chartType, all);

         if(i == 0 && !all) {
            if(GraphTypes.isWaterfall(chartType)) {
               fixWaterfallData(elem, names[0]);
            }
            else if(GraphTypes.isBoxplot(chartType)) {
               fixBoxplotData(elem, names);
            }
            else if(GraphTypes.isInterval(chartType)) {
               fixIntervalData(elem, names);
            }
         }

         if(GraphTypes.isPie(chartType)) {
            elem.setCollisionModifier(GraphElement.MOVE_STACK);
         }
         else if(GraphTypes.isStack(chartType) &&
            !GraphTypes.isFunnel(chartType) &&
            // stacking and path not supported by point. (52248)
            (info.getRTPathField() == null ||
             // path is not used other than point/line so it should not be applied. (59441)
               !GraphTypes.isPoint(chartType) && !GraphTypes.isLine(chartType)) &&
            elem.getHint("_sparkline_point_") == null &&
            // show point stack setting handled in creation logic already. (52519)
            !((showPoint || GraphTypes.isArea(chartType)) && elem instanceof PointElement))
         {
            // if as one line, don't stack values. otherwise the values will accumulate like
            // a running total. this will only draw line across one point on each x tick. (62520)
            if(showPoint && desc.getPlotDescriptor().isOneLine() && elem instanceof LineElement) {
               elem.setCollisionModifier(GraphElement.MOVE_NONE);
            }
            else {
               elem.setCollisionModifier(GraphElement.STACK_SYMMETRIC);
            }
         }

         // for data with brushing, editable is false
         if(all) {
            elem.setHint("editable", "false");
         }
         // for data without brushing, overlay stores the target element
         else if(adata != null && alls != null && i < alls.size()) {
            elem.setHint("overlay", alls.get(i));
            alls.get(i).setHint("overlaid", elem);
         }
      }

      // the arrows take no frames and no scale. they have the bar's dimensions, so in a facet
      // they are made in the cells the bars are made in. added last, the bar stays element 0
      if(ganttLinks != null) {
         for(String dim : elements.get(0).getDims()) {
            ganttLinks.addDim(dim);
         }

         graph.addElement(ganttLinks);
      }

      AestheticRef sref = info.getSizeField();

      if(sref != null && !sref.isEmpty()) {
         SizeFrame sframe = (SizeFrame) sref.getVisualFrame();
         sframe = sframe == null ? info.getSizeFrame() : sframe;
         fixSizeFrame(sframe, chartType, null);
      }

      return elements;
   }

   /**
    * Get the chart type when not separated.
    */
   protected int getChartType() {
      if(info.isMultiStyles()) {
         throw new MessageException(Catalog.getCatalog().getString(
               "em.common.graph.invalidCaller"), LogLevel.WARN, true,
                                    ConfirmException.INFO);
      }

      return info.getRTChartType();
   }

   // @by ChrisSpagnoli bug1431601287124 2015-5-21
   /**
    * Returns flag if given chart field is a "stacked" chart
    */
   private boolean isStackChart(String field) {
      int chartType = GraphTypeUtil.getChartType(field, info);
      return(chartType == GraphTypes.CHART_BAR_STACK ||
             chartType == GraphTypes.CHART_3D_BAR_STACK ||
             chartType == GraphTypes.CHART_LINE_STACK ||
             chartType == GraphTypes.CHART_AREA_STACK ||
             chartType == CHART_STEP_STACK ||
             chartType == GraphTypes.CHART_STEP_AREA_STACK ||
             chartType == GraphTypes.CHART_POINT_STACK);
   }

   /**
    * Create the graph coordinate use inner coord.
    */
   protected Coordinate createCoord(Coordinate coord) {
      return createCoord(new Coordinate[] {coord}, -1, true);
   }

   /**
    * Create the graph coordinate use inner coord.
    */
   protected Coordinate createCoord(Coordinate coord, int chartType) {
      return createCoord(new Coordinate[] {coord}, chartType, true);
   }

   /**
    * Create the graph coordinate use inner coord.
    */
   protected Coordinate createCoord(Coordinate[] coords, int chartType, boolean vertical) {
      PlotDescriptor plotdesc = desc.getPlotDescriptor();
      Coordinate coordinate;

      if(coords.length > 1) {
         if(vertical) {
            Coordinate[] coords2 = new Coordinate[coords.length];

            for(int i = 0; i < coords2.length; i++) {
               coords2[i] = coords[coords.length - i - 1];
            }

            coords = coords2;
         }

         FacetCoord facet = new FacetCoord(null, coords, vertical);
         coordinate = facet;
         facet.setFacetGrid(plotdesc.isFacetGrid());
         facet.setGridColor(plotdesc.getFacetGridColor());
      }
      else if(coords.length == 1) {
         coordinate = coords[0];
      }
      else {
         throw new MessageException(Catalog.getCatalog().getString(
            "em.common.graph.cooNotEmpty"), LogLevel.WARN, true,
                                    ConfirmException.INFO);
      }

      ArrayList<String> xfields = new ArrayList<>(xdims);
      ArrayList<String> yfields = new ArrayList<>(ydims);

      if(xfields.size() > 0 && isXConsumed(chartType)) {
         xfields.remove(xfields.size() - 1);
      }

      if(yfields.size() > 0 && isYConsumed(chartType)) {
         yfields.remove(yfields.size() - 1);
      }

      int xlength = xfields.size() - 1;
      int ylength = yfields.size() - 1;
      RectCoord innermostCoord = null;
      List<Scale> xscales = new ArrayList<>();
      List<Scale> yscales = new ArrayList<>();

      // xscales/yscales are used to find the inner most axis line style/colors in
      // setAxisGridStyle(), and it should use the inner coord if exists. (57765)
      extractScales(coordinate, xscales, yscales);

      while(xlength >= 0 || ylength >= 0) {
         Scale xscale = xlength < 0 ? null : new CategoricalScale(xfields.get(xlength));
         Scale yscale = ylength < 0 ? null : new CategoricalScale(yfields.get(ylength));

         // create scales here so script could access them and change spec
         if(xscale == null) {
            xscale = GTool.createFakeScale(yscale);
         }

         if(yscale == null) {
            yscale = GTool.createFakeScale(xscale);
         }

         if((isGantt(chartType) || topDownApplied) && yscale instanceof CategoricalScale) {
            ((CategoricalScale) yscale).setReversed(true);
         }

         RectCoord outer = new RectCoord(xscale, yscale);
         boolean created = false;

         ((CategoricalScale) xscale).setProjection(false);
         ((CategoricalScale) yscale).setProjection(false);
         // facet uses unweighted index for overall layout. (53949)
         ((CategoricalScale) xscale).setWeightedScale(false);
         ((CategoricalScale) yscale).setWeightedScale(false);
         fixCoordProperties(outer, 0);

         if(innermostCoord == null) {
            innermostCoord = outer;

            if(GraphTypes.isFunnel(info.getRTChartType())) {
               setFunnelAxisColor(outer, coords);
            }
         }

         // for multi-measure, a facet is created without outer.
         // we should reuse it instead of creating a new facet
         if(coordinate instanceof FacetCoord) {
            FacetCoord fcoord = (FacetCoord) coordinate;

            if(fcoord.getOuterCoordinate() == null) {
               fcoord.setOuterCoordinate(outer);
               created = true;
            }
         }

         if(coordinate == null) {
            // coordinate is null if map has no geo ref
            coordinate = outer;
         }
         else if(!created) {
            FacetCoord facet = new FacetCoord(outer, coordinate);
            facet.setFacetGrid(plotdesc.isFacetGrid());
            facet.setGridColor(plotdesc.getFacetGridColor());
            coordinate = facet;
         }

         Scale prevX = xscales.isEmpty() ? null : xscales.get(xscales.size() - 1);
         Scale prevY = yscales.isEmpty() ? null : yscales.get(yscales.size() - 1);
         xscales.add(xscale);
         yscales.add(yscale);

         setAxisGridStyle(coords, innermostCoord, xscale, "y", xscales, yscales, plotdesc, prevX);
         setAxisGridStyle(coords, innermostCoord, yscale, "x", yscales, xscales, plotdesc, prevY);

         xlength--;
         ylength--;
      }

      if(coordinate instanceof FacetCoord) {
         FacetCoord facet = (FacetCoord) coordinate;

         // create outer coord for script to access
         if(facet.getOuterCoordinate() == null) {
            RectCoord outer = new RectCoord(GTool.createFakeScale(null),
                                            GTool.createFakeScale(null));
            facet.setOuterCoordinate(outer);
         }
      }

      info.setFacet(coordinate instanceof FacetCoord);
      return coordinate;
   }

   // extract scales from coordinate.
   private void extractScales(Coordinate coord, List<Scale> xscales, List<Scale> yscales) {
      // can't use getAxesAt() since at this point axes haven't been created yet.

      if(coord instanceof FacetCoord) {
         TileCoord tile = ((FacetCoord) coord).getProtoInnerCoord();
         Coordinate[] inners = tile.getCoordinates();

         if(((FacetCoord) coord).isVertical()) {
            extractScales(inners[inners.length - 1], xscales, yscales);
         }
         else {
            extractScales(inners[0], xscales, yscales);
         }

         extractScales(((FacetCoord) coord).getOuterCoordinate(), xscales, yscales);
      }
      else if(coord instanceof RectCoord) {
         Scale xscale = ((RectCoord) coord).getXScale();
         Scale yscale = ((RectCoord) coord).getYScale();
         boolean inverted = GTool.getRotation(coord.getCoordTransform()) != 0;

         if(xscale != null) {
            if(inverted) {
               yscales.add(xscale);
            }
            else {
               xscales.add(xscale);
            }
         }

         if(yscale != null) {
            if(inverted) {
               xscales.add(yscale);
            }
            else {
               yscales.add(yscale);
            }
         }
      }
   }

   // copy the outer top axis line color to (hidden) y axis (at bottom). since the
   // labels are always hidden on the y axis so a user can't se tthe axis color,
   // so we apply the top axis color instead.
   private void setFunnelAxisColor(RectCoord outer, Coordinate[] coords) {
      for(Coordinate coord : coords) {
         if(coord instanceof RectCoord) {
            Scale linear = ((RectCoord) coord).getYScale();
            Scale top = ((RectCoord) coord).getXScale();
            Scale topFacetAxis = outer.getXScale();

            if(linear != null) {
               if(top != null) {
                  linear.getAxisSpec().setLineColor(top.getAxisSpec().getLineColor());
                  linear.getAxisSpec().setLineVisible(top.getAxisSpec().isLineVisible());
                  copySeededOff(top.getAxisSpec(), linear.getAxisSpec());

                  // modern keeps the value line off unless the author set the stage line
                  if(vizContext.modern && !getAxisDescriptor(top, "x").isUserLineVisible()) {
                     seedLineOff(linear.getAxisSpec());
                  }
               }

               if(topFacetAxis != null && topFacetAxis.getFields().length > 0 &&
                  topFacetAxis.getAxisSpec().isLineVisible())
               {
                  linear.getAxisSpec().setLine2Color(topFacetAxis.getAxisSpec().getLineColor());
               }
            }
         }
      }
   }

   // set the facet grid line style/color.
   private void setAxisGridStyle(Coordinate[] coords, RectCoord innermostCoord, Scale scale,
                                 String otherAxis, List<Scale> scales, List<Scale> otherScales,
                                 PlotDescriptor plotdesc, Scale prevScale)
   {
      if(scale != null) {
         // table grid, apply facet grid color to all facet grids since axis is hidden
         // with sparkline and axis line color can't be set.
         // FacetGrid uses axis line color if grid color is not set.
         if(plotdesc.isFacetGrid() && innermostCoord != null && isSparkline()) {
            scale.getAxisSpec().setGridColor(plotdesc.getFacetGridColor());
            scale.getAxisSpec().setGridStyle(StyleConstants.THIN_LINE);
         }
         else if(!isSparkline()) {
            boolean otherLineVisible = isAxisLineVisible(innermostCoord, coords, otherAxis);
            boolean thisLineVisible = isAxisLineVisible(innermostCoord, coords,
                                                        "x".equals(otherAxis) ? "y" : "x");
            ChartRef[] otherFields = "x".equals(otherAxis) ? info.getXFields() : info.getYFields();
            int chartType = info.getRTChartType();
            boolean hasOtherAxis = Arrays.stream(otherFields)
               .filter(a -> !GraphTypes.isRadar(chartType) && !GraphTypes.isPie(chartType) ||
                  isDimensionRef(a))
               .count() > 0;

            // a fake scale may be created when the number of dimensions on x/y of a facet
            // is not balanced. should the real axis line color. (57687)
            if(prevScale != null && isHiddenAxis(scale)) {
               scale.getAxisSpec().setLineColor(prevScale.getAxisSpec().getLineColor());
            }

            // for y (horizontal) grid, show grid line if any of the following is true:
            // 1. any x axis line is visible.
            // 2. there is no x axis binding (so user can't control the axis line visibility),
            //    AND y axis line is visible (so user can turn off all grid lines by hiding
            //    y axis line).
            // vice versa for x grid.

            if(otherLineVisible || thisLineVisible && !hasOtherAxis) {
               scale.getAxisSpec().setGridStyle(StyleConstants.THIN_LINE);
               Color otherLineColor = getLineColor(otherScales);

               if(otherLineVisible) {
                  scale.getAxisSpec().setGridColor(otherLineColor);
               }

               // if this is a fake scale (no binding), users can't control the line color.
               // so if showing line, should use the other axis's line color so it responds
               // to user changes and looks nicer. (57647)
               if(isHiddenAxis(scale) && otherLineColor != null && prevScale == null) {
                  scale.getAxisSpec().setLineColor(otherLineColor);
               }
            }
            else {
               scale.getAxisSpec().setGridStyle(GraphConstants.NONE);
            }
         }

         scale.getAxisSpec().setAxisStyle(AxisSpec.AXIS_DOUBLE);
      }
   }

   private boolean isHiddenAxis(Scale scale) {
      return scale instanceof CategoricalScale && scale.getFields().length == 0 ||
         GraphTypes.isFunnel(info.getRTChartType()) && scale instanceof LinearScale;
   }

   // Get the first visible axis line color. The scales are ordered from the inner-most
   // to outer-most in the facet.
   private Color getLineColor(List<Scale> scales) {
      return scales.stream().filter(s -> isLineShown(s.getAxisSpec()))
         .map(s -> s.getAxisSpec().getLineColor()).findFirst().orElse(null);
   }

   /**
    * Check if the inner axis line is visible.
    */
   private boolean isAxisLineVisible(Coordinate outer, Coordinate[] coords, String type) {
      for(Coordinate coord : coords) {
         if(coord instanceof RectCoord) {
            if(isAxisLineVisible((RectCoord) coord, type)) {
               return true;
            }
         }
      }

      if(outer instanceof RectCoord) {
         return isAxisLineVisible((RectCoord) outer, type);
      }

      // don't hide facet grid if the axis doesn't exist to control the border
      return true;
   }

   private boolean isAxisLineVisible(RectCoord rect, String type) {
      return type.equals("x") && isAxisLineVisible(rect.getScaleAt(Coordinate.BOTTOM_AXIS)) ||
         type.equals("y") && isAxisLineVisible(rect.getScaleAt(Coordinate.LEFT_AXIS));
   }

   private boolean isAxisLineVisible(Scale scale) {
      if(scale == null || scale.getFields().length == 0) {
         return false;
      }

      return isLineShown(scale.getAxisSpec());
   }

   // a line off only because of the modern seed still counts for the facet separators
   private boolean isLineShown(AxisSpec spec) {
      return spec.isLineVisible() || seededOffLines.contains(spec);
   }

   // a line copied from another axis is off by the seed only when its source is
   private void copySeededOff(AxisSpec from, AxisSpec to) {
      if(seededOffLines.contains(from)) {
         seededOffLines.add(to);
      }
      else {
         seededOffLines.remove(to);
      }
   }

   // turn a shown line off as the modern seed does, so it still counts for the facet separators
   private void seedLineOff(AxisSpec spec) {
      if(spec.isLineVisible()) {
         spec.setLineVisible(false);
         seededOffLines.add(spec);
      }
   }

   /**
    * Create a scale.
    */
   protected Scale createScale(AxisDescriptor axis, DataSet data, String[] aflds,
                               ChartAggregateRef[] arefs)
   {
      Scale scale = axis.isLogarithmicScale() ?
         new LogScale(aflds) : createMeasureScale(data, aflds, arefs);

      if(scale instanceof LinearScale) {
         ((LinearScale) scale).setReversed(axis.isReversed());
         ((LinearScale) scale).setSharedRange(axis.isSharedRange());
      }

      return scale;
   }

   /**
    * Get the ChartRef for specified field name.
    * @param fullname true to compare the full name of the chart ref.
    * @param refs if not null, look for the ref on the list. Otherwise look at
    * x and y refs.
    */
   protected ChartRef getChartRef(String fld, boolean fullname, ChartRef[] refs) {
      ChartRef[][] xyrefs;

      if(refs != null) {
         xyrefs = new ChartRef[][] {refs};
      }
      else {
         ChartRef[] yrefs = info.getRTYFields();
         ChartRef[] xrefs = info.getRTXFields();
         xyrefs = new ChartRef[][] {xrefs, yrefs};
      }

      for(int i = 0; i < xyrefs.length; i++) {
         ChartRef[] refs0 = xyrefs[i];

         for(int j = 0; j < refs0.length; j++) {
            if(fullname && GraphUtil.equalsName(refs0[j], fld) ||
               !fullname && fld.equals(refs0[j].getName()))
            {
               return refs0[j];
            }
         }
      }

      return null;
   }

   /**
    * Check if x dimension was consumed.
    * @param chartType the chart style.
    */
   protected boolean isXConsumed(int chartType) {
      if(ymeasures.size() == 0) {
         return false;
      }

      if(GraphTypes.isPolar(chartType) || GraphTypes.isMap(chartType)) {
         return false;
      }

      if(xmeasures.size() > 0) {
         return false;
      }

      return xdims.size() > 0;
   }

   /**
    * Check if y dimension was consumed.
    * @param chartType the chart style.
    */
   protected boolean isYConsumed(int chartType) {
      if(xmeasures.size() == 0) {
         return false;
      }

      if(GraphTypes.isPolar(chartType) || GraphTypes.isMap(chartType)) {
         return false;
      }

      if(ymeasures.size() > 0) {
         return false;
      }

      return ydims.size() > 0;
   }

   /**
    * Init graph element properties.
    * @param elem, the graph element need to add dimensions.
    * @param chartType the chart style.
    * @param names the variable field names.
    * @param xname the xvariable name.
    * @param all true if data without brushing, false otherwise.
    */
   private void initElement(GraphElement elem, int chartType, String[] names,
                            String xname, boolean all)
   {
      if(fake) {
         elem.setHint("_fake_", "true");
      }

      if(elem instanceof PointElement && GraphTypes.isContour(info.getChartType())) {
         // if there is only one row, no contour will be drawn. we just draw a circle to
         // represent it. (52290)
         if(data.getRowCount() == 1) {
            elem.setShapeFrame(new StaticShapeFrame(GShape.FILLED_CIRCLE));
            elem.setSizeFrame(new StaticSizeFrame(1));
         }
         else {
            elem.setShapeFrame(new StaticShapeFrame(GShape.NIL));
         }

         ((PointElement) elem).setContour(true);
      }

      int chartType2 = chartType;
      elem.setAutoTextColor(elem instanceof TreemapElement || elem instanceof RelationElement);

      for(int i = 0; i < names.length; i++) {
         if(GraphTypes.isWaterfall(chartType) && "true".equals(elem.getHint("_waterfall_"))) {
            String var = SumDataSet.SUM_HEADER_PREFIX + names[i];
            Scale scale = scales.get(names[i]);

            elem.addVar(var);

            // for waterfall, we should re-init scale properly
            if(scale instanceof LinearScale) {
               String[] flds = scale.getFields();
               String[] nflds = new String[flds.length + 1];

               System.arraycopy(flds, 0, nflds, 0, flds.length);
               nflds[flds.length] = var;
               scale.setFields(nflds);

               for(int j = 0; j < flds.length; j++) {
                  scales.put(flds[j], scale);
               }

               scales.put(var, scale);
            }

            ColorFrame color = (ColorFrame) cvisitor.getSummaryFrame(names[i]);

            if(color != null && !isBrushingSource() && adata == null &&
               elem.getColorFrame() == null)
            {
               elem.setColorFrame(color);
            }
            // a modern brush target's Total keeps its own colour, receding on the all-data layer
            else if(companionBrushing && color != null && isBrusingTarget() &&
                    elem.getColorFrame() == null)
            {
               elem.setColorFrame(createBrushingTargetColorFrame(all, color));
            }
            // for brush source summary, always apply gray color
            else if(isBrushingSource()) {
               if(companionBrushing && color != null) {
                  // a bare frame rather than a composite, so BrushedMarks cannot ask it whether a
                  // mark is brushed. every summary mark on a brush source is unbrushed, which is
                  // what the legacy flat frame answers too, so this is a trap and not a live bug.
                  elem.setColorFrame(
                     new CompanionBrushColorFrame(null, false, color, vizContext.dark));
               }
               else {
                  StaticColorFrame frame2 = new StaticColorFrame();
                  frame2.setUserColor(brushDimColor);
                  elem.setColorFrame(frame2);
               }
            }

            TextureFrame texture = (TextureFrame) tvisitor.getSummaryFrame(names[i]);

            if(texture != null) {
               elem.setTextureFrame(texture);
            }

            StaticSizeFrame sizeFrame = new StaticSizeFrame();
            SizeFrame size0 = szstrategy.getFrame(names[i]);
            double sumSize = size0 instanceof StaticSizeFrame
               ? ((StaticSizeFrame) size0).getSize() : 30;
            sizeFrame.setSize(sumSize, CompositeValue.Type.DEFAULT);
            elem.setSizeFrame(sizeFrame);
         }
         else if("true".equals(elem.getHint("_sparkline_point_"))) {
            CalcColumn pcol = new SparklinePoint(names[i]);

            elem.addVar(pcol.getHeader());
            data.addCalcColumn(pcol);

            // don't fill with 0 for the sparkline point. (58941)
            for(CalcRow calcRow : data.getCalcRows()) {
               if(calcRow instanceof TimeSeriesRow) {
                  ((TimeSeriesRow) calcRow).setMissingValue(pcol.getHeader(), null);
               }
            }

            Scale scale = scales.get(names[i]);
            String[] flds = scale.getFields();
            String[] nflds = new String[flds.length + 1];

            System.arraycopy(flds, 0, nflds, 0, flds.length);
            nflds[flds.length] = pcol.getHeader();
            scale.setFields(nflds);
            scale.setDataFields(nflds);
         }
         else if(GraphTypes.isRadar(chartType)) {
            if(ymeasures.size() > 1) {
               elem.addDim(names[i]);
            }
            else {
               elem.addVar(names[i]);
            }
         }
         else if(GraphTypes.isTreemap(chartType)) {
            TreemapElement treemap = (TreemapElement) elem;
            treemap.addTreeDim(names[i]);

            if(info.getChartType() == CHART_CIRCLE_PACKING) {
               for(int k = 0; k < info.getRTGroupFields().length + 1; k++) {
                  CompositeTextFormat fmt = desc.getPlotDescriptor().getCircleFormat(k);
                  treemap.setBackground(k, fmt.getBackgroundWithAlpha());
               }
            }
         }
         else if(GraphTypes.isRelation(chartType)) {
            if(i == 0) {
               ((RelationElement) elem).setSourceDim(names[i]);
            }
            else {
               ((RelationElement) elem).setTargetDim(names[i]);
            }
         }
         else if(GraphTypes.isGantt((chartType))) {
            // [start, end, milestone, progress, baselineStart, baselineEnd]. progress and the
            // baseline are never vars: the bar reads them per row (setProgressVar,
            // setBaselineVars), a var would draw a second bar
            if(elem instanceof IntervalElement) {
               chartType2 = CHART_BAR;

               if(i < 2) {
                  if(elem.getVarCount() > 0) {
                     ((IntervalElement) elem).setBaseVar(names[i]);
                  }
                  else {
                     elem.addVar(names[i]);
                  }
               }
            }
            else if(elem instanceof PointElement && i == 2) {
               chartType2 = CHART_POINT;
               elem.addVar(names[i]);
            }
         }
         else if(GraphTypes.isMekko(chartType)) {
            elem.addVar(names[i]);
         }
         else if(GraphTypes.isBoxplot(chartType)) {
            for(String name : names) {
               if(elem instanceof SchemaElement) {
                  ((SchemaElement) elem).addSchema(BoxDataSet.MAX_PREFIX + name,
                                                   BoxDataSet.Q75_PREFIX + name,
                                                   BoxDataSet.MEDIUM_PREFIX + name,
                                                   BoxDataSet.Q25_PREFIX + name,
                                                   BoxDataSet.MIN_PREFIX + name);
               }
               else {
                  elem.addVar(name);
               }
            }
         }
         else if(GraphTypes.isSchema(chartType)) {
            ((SchemaElement) elem).addSchema(names);
            break;
         }
         else if(GraphTypes.isInterval(chartType) && elem instanceof IntervalElement) {
            String topCol = IntervalDataSet.getTopColumn(names[i]);
            Scale scale = scales.get(names[i]);
            String[] fields = ArrayUtils.add(scale.getFields(), topCol);
            scale.setFields(fields);
            scale.setDataFields(fields);
            ((IntervalElement) elem).addInterval(names[i], topCol);
         }
         else {
            elem.addVar(names[i]);
         }
      }

      // set frames
      if(GraphTypeUtil.supportsFrame(info, chartType2, getColorFrame(elem), elem,
                                     desc.getPlotDescriptor()) && elem.getColorFrame() == null)
      {
         if(all) {
            // if this is multi-styles, the acolor contained the global
            // color frame as the base. we need to get the per measure
            // color frame for base since the global one is meaningless.
            // this is needed to maintain the categorical field in the
            // color frame so the LineElement can find the field for
            // group fields to separate the data for lines.
            if(info.isMultiAesthetic() && acolor instanceof CompositeColorFrame) {
               CompositeColorFrame cframe = (CompositeColorFrame) acolor;
               ColorFrame color0 = getColorFrame(elem);

               if(color0 != null) {
                  while(cframe.getFrameCount() > 1) {
                     cframe.removeFrame(1);
                  }

                  VisualFrame dim = cframe.getFrameCount() > 0 ? cframe.getFrame(0) : null;

                  // the companion frame answers before the base, so it has to recede from the
                  // per measure frame added below rather than from the global one replaced here
                  if(dim instanceof CompanionBrushColorFrame) {
                     cframe.removeFrame(0);
                     cframe.addFrame(((CompanionBrushColorFrame) dim).withBase(color0));
                  }

                  cframe.addFrame(color0);
               }
            }

            elem.setColorFrame(acolor);
            acolor.setBrightness(1);
         }
         else {
            elem.setColorFrame(getColorFrame(elem));
            elem.getColorFrame().setBrightness(1);
         }

         // sparkline bar hardcoded to use red for negative color
         if(isSparkline() && elem instanceof IntervalElement &&
            elem.getColorFrame() instanceof CategoricalColorFrame)
         {
            CategoricalColorFrame c1 = (CategoricalColorFrame) elem.getColorFrame();
            Object[] fields = c1.getScale().getFields();

            if(fields.length == 0) {
               StaticColorFrame c2 = new StaticColorFrame(c1.getColor(0));

               c2.setField(elem.getVar(0));
               c2.setNegativeColor(SOFT_RED);
               elem.setColorFrame(c2);
            }
         }

         switch(chartType2) {
         case GraphTypes.CHART_LINE:
         case GraphTypes.CHART_LINE_STACK:
         case CHART_STEP:
         case CHART_JUMP:
         case GraphTypes.CHART_POINT:
         case GraphTypes.CHART_POINT_STACK:
         case GraphTypes.CHART_RADAR:
         case GraphTypes.CHART_CANDLE:
         case GraphTypes.CHART_STOCK:
         case GraphTypes.CHART_BOXPLOT:
            ColorFrame frame = getColorFrame(elem);

            // darken color for line and points so they stand out more (classic and report-engine
            // charts only; a modern chart draws its frame colour); direction colours draw as is
            if(!info.isColorChanged(elem.getVars()) && !GraphTypeUtil.isHeatMap(info) &&
               dateComparison == null && !directionColors)
            {
               // multi element should not share a darken color frame
               ColorFrame color0 = (ColorFrame) (all ? acolor : frame).clone();

               // a modern chart keeps its own frame undarkened, so the legend keeps its element
               // and the mark equals the Color tile
               if(!keepsPaletteBrightness(elem)) {
                  setColorFrameBrightness(elem, frame, color0);
               }

               elem.setColorFrame(color0);
            }
         }
      }
      else if(elem instanceof PolygonElement && elem.getColorFrame() == null) {
         elem.setColorFrame(new StaticColorFrame(new Color(242, 239, 233)));
      }

      if(GraphTypeUtil.supportsFrame(info, chartType2, getShapeFrame(elem), elem,
                                     desc.getPlotDescriptor()) &&
         (elem.getShapeFrame() == null ||
          GraphTypes.isGantt(chartType) && !isDefaultGanttMilestone(elem)))
      {
         fixShapeFrame(getShapeFrame(elem), elem);
      }

      // with a milestone, the bars keep a color only if it holds for the whole bar; done after
      // the shape so the milestone shape is fixed with the colors it had
      if(!all && isGanttMilestoneChart(chartType)) {
         scopeGanttColors(elem, names);
      }

      // the summary bars of a collapsed Gantt level are drawn in a neutral color, not by a
      // field, so they add no color legend
      if(!all && elem instanceof IntervalElement && GraphTypes.isGantt(chartType) &&
         isGanttSummary())
      {
         elem.setColorFrame(getGanttStaticColor(elem, elem.getColorFrame()));
      }

      if(GraphTypeUtil.supportsFrame(info, chartType2, getSizeFrame(null), elem,
                                     desc.getPlotDescriptor()) &&
         !GraphTypeUtil.isHeatMap(info) && elem.getSizeFrame() == null)
      {
         SizeFrame sizes = (SizeFrame) fixSizeFrame(getSizeFrame(elem), chartType, elem);

         // if overlaying point on line, don't make it too big
         if(elem.getHint("_show_point_") != null && elem instanceof PointElement) {
            if(sizes instanceof StaticSizeFrame) {
               // don't make point too large. (53042)
               double nsize = Math.max(0, sizes.getSize(null) - 2);
               sizes = new StaticSizeFrame((int) nsize);
            }
            else if(sizes instanceof StackedMeasuresSizeFrame) {
               SizeFrame defaultSizes = ((StackedMeasuresSizeFrame) sizes).getDefaultFrame();

               if(defaultSizes instanceof CategoricalSizeFrame) {
                  CategoricalSizeFrame csizes = (CategoricalSizeFrame) defaultSizes;

                  for(Object key : csizes.getStaticValues()) {
                     double size = csizes.getSize(key);
                     csizes.setSize(key, Math.max(1, size - 2));
                  }
               }
            }
         }

         if(GraphTypes.isTreemap(chartType) || GraphTypes.isMekko(chartType)) {
            // for treemap and mekko, size range doesn't make sense. force to use value range.
            if(sizes instanceof LinearSizeFrame) {
               sizes = new TreemapSizeFrame(sizes.getField());
            }
         }

         if((GraphTypes.isTreemap(chartType) || GraphTypes.isRelation(chartType)) && all &&
            (sizes instanceof LinearSizeFrame || sizes instanceof CategoricalSizeFrame))
         {
            String allfield = BrushDataSet.ALL_HEADER_PREFIX + sizes.getField();

            if(data != null && data.indexOfHeader(allfield) >= 0) {
               sizes = (SizeFrame) sizes.clone();
               sizes.setField(allfield);
            }
         }

         elem.setSizeFrame(sizes);
      }

      applyModernMarkRules(elem, chartType);

      // for interval, set a shape with border if the size is max so the bars
      // can still be looked apart
      if(elem instanceof IntervalElement) {
         SizeFrame size2 = elem.getSizeFrame();

         if(size2 instanceof StaticSizeFrame) {
            boolean outline = !desc.isApplyEffect() &&
               !GraphTypes.isPie(chartType) &&
               !GraphTypes.isFunnel(chartType) &&
               size2.getSize(null) == size2.getLargest();
            GShape barshape = GShape.SQUARE.create(outline, true);

            elem.setShapeFrame(new StaticShapeFrame(barshape));

            // fill the middle circle with label
            if(GraphTypes.isDonut(info)) {
               if(size2.getSize(null) < size2.getLargest()) {
                  elem.setLabelPlacement(GraphConstants.CENTER_FILL);
               }
               // don't place outer label to the middle. (57561)
               else {
                  elem.setLabelPlacement(GraphConstants.TOP);
               }
            }
         }
      }

      if(elem instanceof PointElement && fake) {
         if(isStackedGraph()) {
            elem.setCollisionModifier(GraphElement.MOVE_STACK);
         }
         // only a single dim, dot plot.
         else if(GraphTypeUtil.isDotPlot(getChartInfo())) {
            elem.setCollisionModifier(GraphElement.MOVE_STACK, false);
         }
         // if no measure, it's a heatmap where point is created at intersection of two dimension
         // shouldn't move it
         else {
            elem.setCollisionModifier(GraphElement.MOVE_NONE);
         }
      }

      // outliers of boxplot should not be moved around
      if(elem instanceof PointElement && GraphTypes.isBoxplot(chartType)) {
         elem.setCollisionModifier(GraphElement.MOVE_NONE);
      }

      // Shape is scoped to the milestone of a Gantt, so it doesn't texture the bars
      if(GraphTypeUtil.supportsFrame(chartType2, getTextureFrame(elem), desc.getPlotDescriptor()) &&
         elem.getTextureFrame() == null && !isGanttMilestoneBar(elem, chartType))
      {
         TextureFrame textureFrame = getTextureFrame(elem);

         elem.setTextureFrame(textureFrame);

         if(elem instanceof TreemapElement && (textureFrame instanceof CategoricalTextureFrame ||
            textureFrame instanceof LinearTextureFrame))
         {
            elem.setAutoTextColor(false);
         }
      }

      if(GraphTypeUtil.supportsFrame(chartType2, getLineFrame(elem), desc.getPlotDescriptor()) &&
         elem.getLineFrame() == null)
      {
         elem.setLineFrame(getLineFrame(elem));
      }

      // ignore text if it's the base of brushed data, only show on brushed data
      PlotDescriptor plotdescText = desc.getPlotDescriptor();
      // A textLayout on the PlotDescriptor (or any aggregate) drives text independently of
      // textField — supportsFrame returns false when getTextFrame() is null, so we must
      // allow the block through when a textLayout is active.
      boolean hasTextLayout = plotdescText != null && plotdescText.getTextLayout() != null;

      if(!hasTextLayout && info.isMultiAesthetic()) {
         for(ChartAggregateRef _aggr : info.getAestheticAggregateRefs(true)) {
            if(_aggr.getTextLayout() != null) {
               hasTextLayout = true;
               break;
            }
         }
      }

      if((GraphTypeUtil.supportsFrame(info, chartType2, getTextFrame(elem), elem,
                                     desc.getPlotDescriptor()) || hasTextLayout) &&
         // don't show middle text in donut pie when brushed
         (adata == null || !GraphTypes.isPie(info.getChartType()) ||
          elem.getVarCount() > 0 && ymeasures.indexOf(elem.getVar(0)) < 1) &&
         // tree overlay draws highlight in-place so should apply the text to _all_. (52347)
         (!all || elem instanceof RelationElement) &&
         elem.getTextFrame() == null &&
         // Text is scoped to the milestone of a Gantt, so it doesn't label the bars, unless its
         // field has one value for each bar (the task), as the color field of a bar does
         (!isGanttMilestoneBar(elem, chartType) || isGanttBarText(elem, names)))
      {
         if(!"true".equals(elem.getHint("_pareto_")) &&
            !"true".equals(elem.getHint("_sparkline_point_")) &&
            // map contour labels are drawn on PointElement if it exists
            // (see MapGenerator.createEGraph0).
            !(info.getChartType() == GraphTypes.CHART_MAP_CONTOUR &&
               elem instanceof PolygonElement && !GraphUtil.containsMapPoint(info)) &&
            !"true".equals(elem.getHint("_show_point_")))
         {
            // Resolve the active layout (per-aggregate first, else chart-level).
            ChartAggregateRef textAggr = null;

            if(info.isMultiAesthetic() && names != null && names.length > 0) {
               java.util.Set<String> nameSet =
                  new java.util.HashSet<>(java.util.Arrays.asList(names));
               for(ChartAggregateRef aggr : info.getAestheticAggregateRefs(true)) {
                  if(nameSet.contains(aggr.getFullName())) {
                     textAggr = aggr;
                     break;
                  }
               }
            }

            PlotDescriptor plotdesc2 = desc.getPlotDescriptor();
            TextLayout textLayout = (textAggr != null && textAggr.getTextLayout() != null)
               ? textAggr.getTextLayout().clone()
               : (plotdesc2 != null && plotdesc2.getTextLayout() != null
                  ? plotdesc2.getTextLayout().clone() : null);

            // The real, resolved refs backing the layout (per-aggregate or chart-level).
            java.util.List<AestheticRef> layoutRefs =
               (textAggr != null && !textAggr.getTextLayoutFields().isEmpty())
                  ? textAggr.getTextLayoutFields()
                  : ((AbstractChartInfo) info).getTextLayoutFields();

            if(textLayout != null && !layoutRefs.isEmpty()) {
               java.util.List<Integer> orderedIdx = textLayout.getFieldIndices();
               java.util.List<Integer> keptIdx = new java.util.ArrayList<>();
               java.util.List<String> cols = new java.util.ArrayList<>();
               java.util.List<Format> formats = new java.util.ArrayList<>();
               java.util.List<TextSpec> fieldSpecs = new java.util.ArrayList<>();

               for(int idx : orderedIdx) {
                  if(idx < 0 || idx >= layoutRefs.size()) {
                     continue;
                  }

                  AestheticRef ref = layoutRefs.get(idx);
                  DataRef rt = ref.getRTDataRef() != null ? ref.getRTDataRef() : ref.getDataRef();
                  String col = (rt instanceof VSDataRef)
                     ? ((VSDataRef) rt).getFullName() : (rt != null ? rt.getName() : null);

                  if(col == null) {
                     continue;
                  }

                  cols.add(col);
                  keptIdx.add(idx);
                  CompositeTextFormat ctf = (ref.getDataRef() instanceof ChartRef)
                     ? ((ChartRef) ref.getDataRef()).getTextFormat() : null;
                  Format userFmt = ctf != null ? GraphUtil.getFormat(ctf) : null;
                  formats.add(userFmt != null ? userFmt : getDefaultFormat(col));
                  fieldSpecs.add(buildFieldSpecFromFormat(ctf));
               }

               if(!cols.isEmpty()) {
                  LayoutTextFrame ltf = new LayoutTextFrame(cols.toArray(new String[0]));
                  ltf.setLayout(remapLayoutIndices(textLayout, keptIdx));
                  ltf.setFieldFormats(formats.toArray(new Format[0]));
                  ltf.setFieldTextSpecs(fieldSpecs.toArray(new TextSpec[0]));
                  ltf.setStaticItemSpecs(buildStaticSpecs(textLayout));
                  elem.setTextFrame(ltf);
               }
               else {
                  elem.setTextFrame(getTextFrame(elem, all));
               }
            }
            else {
               elem.setTextFrame(getTextFrame(elem, all));
            }
         }
      }

      if(elem instanceof TreemapElement && elem.getTextFrame() == null) {
         DataSet data = this.adata != null ? this.adata : this.data;
         CurrentTextFrame textFrame = new CurrentTextFrame(((TreemapElement) elem).getTreeDims());

         if(data instanceof VSDataSet && data.getRowCount() > 0) {
            for(ChartRef ref : info.getRTGroupFields()) {
               String name = ref.getFullName();
               textFrame.setFormat(name, ((VSDataSet) data).getFormat(name, 0));
            }
         }

         elem.setTextFrame(textFrame);
      }

      // all the milestone's frames are set now, so its legends can drop the rows with no milestone
      if(!all && isGanttMilestoneChart(chartType)) {
         initGanttMilestoneFrames(elem, names);
      }

      initElementDimension(elem, chartType, xname, all);

      if(GraphTypes.isStack(chartType2)) {
         if(elem instanceof IntervalElement) {
            ((IntervalElement) elem).setStackGroup(true);
         }

         fixStackElementScale(elem);
      }

      List<String> tiprefs = new ArrayList<>();

      if(info.supportsGroupFields() && info.getGroupFieldCount() > 0) {
         // add tooltip
         ChartRef[] grefs = info.getRTGroupFields();

         if(grefs != null) {
            for(ChartRef ref : grefs) {
               tiprefs.add(ref.getFullName());
            }
         }

         List<String> gdims = new ArrayList<>();

         for(ChartRef ref : grefs) {
            if(GraphUtil.isDimension(ref)) {
               gdims.add(ref.getFullName());
            }
         }

         // add border around each piece otherwise it's not distinguishable
         if(elem instanceof IntervalElement) {
            if(elem.getLineFrame() == null && gdims.size() > 0) {
               elem.setLineFrame(new StaticLineFrame(new GLine(1)));
            }
         }
         // make sure the lines are broken-up by group fields
         else if(elem instanceof LineElement) {
            ((LineElement) elem).setGroupFields(gdims.toArray(new String[0]));
         }
         else if(elem instanceof MekkoElement && gdims.size() > 0) {
            ((MekkoElement) elem).setInnerDimension(gdims.get(0));
         }
      }

      // if text frame is removed to only show the column as tooltip, we should
      // still include the column in the tips
      TextFrame txtframe = getTextFrame(elem);

      if(txtframe != null) {
         tiprefs.add(txtframe.getField());
      }

      // a Gantt bar's Progress is not a var, so list it for the tooltip to show
      if(elem instanceof IntervalElement &&
         ((IntervalElement) elem).getProgressVar() != null)
      {
         tiprefs.add(((IntervalElement) elem).getProgressVar());
      }

      // nor are its Baseline Start and End
      if(elem instanceof IntervalElement bar && bar.getBaselineStartVar() != null) {
         tiprefs.add(bar.getBaselineStartVar());
         tiprefs.add(bar.getBaselineEndVar());
      }

      String[] paths = {};

      if(elem instanceof LineElement || elem instanceof PointElement) {
         paths = elem.getSortFields();
      }

      String[] tipcols = new String[tiprefs.size() + paths.length];

      for(int i = 0; i < tiprefs.size(); i++) {
         tipcols[i] = tiprefs.get(i);
      }

      System.arraycopy(paths, 0, tipcols, tiprefs.size(), paths.length);
      elem.setHint("_tip_columns_", tipcols);

      if(elem instanceof PointElement && voComparator != null) {
         elem.setComparator(voComparator);
      }

      initElementTextID(elem, chartType);
      graph.addElement(elem);
   }

   /**
    * Get the ratio a relation element draws an axis at. A resized axis takes the author's
    * percent, as VGraphPair folds it against the initial ratio 1; an axis the author has not
    * resized keeps no stale ratio.
    */
   private static double getRelationRatio(boolean resized, double ratio, double percent) {
      return !resized ? 1 : percent >= 1 ? percent : ratio;
   }

   /**
    * Set the drawing rules the modern mark adds to an element. The graph package has no mark
    * context, so each rule is a flag on the element that is off for a classic chart.
    */
   private void applyModernMarkRules(GraphElement elem, int chartType) {
      if(!vizContext.modern) {
         return;
      }

      elem.setContrastInk(true);
      elem.setLabelEllipsis(true);

      // a plain point (no size field, no colour field, no author alpha) draws opaque so the dot
      // equals the Color tile; bubbles, field-coloured points and an author alpha keep theirs
      if(GraphTypes.isPoint(chartType)) {
         opaqueIfPlainPoint(elem);
      }

      if(elem instanceof IntervalElement interval) {
         interval.setCornerFloor(true);
         interval.setWidthClamp(isWidthClamped(interval, chartType));
         // a brushed funnel stage keeps the stage's shape and centre
         interval.setStageOverlay(
            (interval.getCollisionModifier() & GraphElement.MOVE_MIDDLE) != 0);

         // a waterfall step and its Total stay at least 2px
         if(interval.isWaterfall()) {
            interval.setMinStepPx(2);
         }

         // a funnel in its own colour steps its stages toward the card
         if(GraphTypes.isFunnel(chartType) &&
            (interval.getCollisionModifier() & GraphElement.MOVE_MIDDLE) != 0)
         {
            interval.setStageStep(getStageStepBase(interval),
                                  VSObjectChromeDefaults.cardComposite(vizContext));
         }
      }
      else if(elem instanceof MekkoElement mekko) {
         mekko.setThinSegmentLine(true);
         // separators take the colour behind the plot instead of white
         mekko.setSeparatorFallback(VSObjectChromeDefaults.cardComposite(vizContext));
      }
      else if(elem instanceof SchemaElement box && box.getPainter() instanceof BoxPainter) {
         box.setBoxCornerRadius(desc.getPlotDescriptor().getBarCornerRadius());
         box.setBoxWidthRule(isBoxWidthRule(box));
         box.setBoxHeightFloor(true);
      }
      else if(elem instanceof SchemaElement candle &&
              candle.getPainter() instanceof CandlePainter)
      {
         SizeFrame size = candle.getSizeFrame();

         // a size the author set or a size binding keeps today's body
         candle.setWidthFloor(!isAuthorSized(candle) && (size == null || size.getField() == null));
         // the body's mask takes the colour behind the plot instead of white
         candle.setMaskFallback(VSObjectChromeDefaults.cardComposite(vizContext));
      }
      else if(elem instanceof SchemaElement stock && stock.getPainter() instanceof StockPainter) {
         // a tick's length does not follow Size
         stock.setWidthFloor(true);
      }
      else if(elem instanceof AreaElement area && chartType == GraphTypes.CHART_FILL_RADAR) {
         area.setSolidOutline(true);
      }
      else if(elem instanceof RelationElement relation) {
         relation.setCornerFloor(true);
         // an author's plot resize keeps today's layout
         relation.setPlotFit(!info.isWidthResized() && !info.isHeightResized());
         relation.setLabelLimit(ModernLabelRule.LIMIT_PX);
         // an outside label's box takes the colour behind the plot instead of white at 0.8
         relation.setLabelBoxFallback(VSObjectChromeDefaults.cardComposite(vizContext));
      }
      else if(elem instanceof TreemapElement treemap) {
         TreemapElement.Type mapType = treemap.getMapType();

         // seams and frame take the colour behind the plot instead of white
         if(mapType != TreemapElement.Type.CIRCLE) {
            treemap.setSeamFallback(VSObjectChromeDefaults.cardComposite(vizContext));
         }

         if(mapType == TreemapElement.Type.SUNBURST || mapType == TreemapElement.Type.ICICLE) {
            treemap.setLevelStep(getLevelStepBase(treemap),
                                 VSObjectChromeDefaults.cardComposite(vizContext));
            // an icicle reads top-down, in its legend's order
            treemap.setTopDown(mapType == TreemapElement.Type.ICICLE);
         }

         // a ring label too long for its segment is cut and ends with an ellipsis
         if(mapType == TreemapElement.Type.SUNBURST) {
            treemap.setHint(CircularVOText.HINT_ELLIPSIS, "true");
         }

         // circle outlines take the axis-line colour instead of light grey
         if(mapType == TreemapElement.Type.CIRCLE) {
            treemap.setOutlineFallback(VSChartChromeDefaults.axisLineColor(vizContext));
         }
      }
   }

   /**
    * Clear the engine default alpha of a plain point of a modern chart so it draws opaque. An
    * author alpha (plot alpha &gt;= 0) is left alone. Run it once the final colour frame is set.
    */
   protected void opaqueIfPlainPoint(GraphElement elem) {
      if(vizContext.modern && elem instanceof PointElement &&
         desc.getPlotDescriptor().getAlpha() < 0 && isPlainPoint(elem))
      {
         elem.setHint(GraphElement.HINT_ALPHA, null);
      }
   }

   /**
    * Check if a point has neither a size field nor a colour field.
    */
   protected boolean isPlainPoint(GraphElement elem) {
      SizeFrame size = elem.getSizeFrame();

      if(size != null && size.getField() != null) {
         return false;
      }

      VisualFrame frame = elem.getColorFrame();

      // highlight and brushing put the element's own frame last
      while(frame instanceof CompositeColorFrame composite && composite.getFrameCount() > 0 &&
         composite.getFrame(composite.getFrameCount() - 1) instanceof ColorFrame)
      {
         frame = composite.getFrame(composite.getFrameCount() - 1);
      }

      // MultiMeasureColorFrame is a CategoricalColorFrame
      return frame instanceof StaticColorFrame stat && stat.getField() == null ||
         frame instanceof CategoricalColorFrame cat && cat.getField() == null;
   }

   /**
    * Get the tree level a sunburst or icicle steps its colours down from: the colour field's
    * level, or the top level with no colour field. A ramp, or a colour field outside the tree,
    * gets no steps (-1).
    */
   private int getLevelStepBase(TreemapElement treemap) {
      AestheticRef colorField = info.getColorField();

      if(colorField == null) {
         return 0;
      }

      if(colorField.getVisualFrame() instanceof LinearColorFrame) {
         return -1;
      }

      return treemap.getTreeDims().indexOf(colorField.getFullName());
   }

   /**
    * Get the colour a funnel steps its stages down from: its own static colour, or null for no
    * steps when a colour field is bound or the author picked the colour.
    */
   private Color getStageStepBase(IntervalElement elem) {
      ColorFrame frame = elem.getColorFrame();

      // highlight and brushing put the funnel's own frame last
      while(frame instanceof CompositeColorFrame composite && composite.getFrameCount() > 0) {
         frame = (ColorFrame) composite.getFrame(composite.getFrameCount() - 1);
      }

      // brushing vars carry a prefix on the measure name
      String[] vars = Arrays.stream(elem.getVars())
         .map(GraphGenerator::getMeasureName).toArray(String[]::new);

      if(vars.length == 0 || info.isColorChanged(vars)) {
         return null;
      }

      // with no colour field, each measure takes its own colour
      if(frame instanceof MultiMeasureColorFrame measures && measures.getField() == null) {
         return measures.getColor(vars[0]);
      }

      if(frame instanceof StaticColorFrame color && color.getField() == null) {
         return color.getColor((Object) null);
      }

      return null;
   }

   /**
    * Check if a modern box plot box is 30% of its slot, 6-28px wide. A size the author set or
    * a size binding keeps today's width.
    */
   private boolean isBoxWidthRule(SchemaElement elem) {
      SizeFrame size = elem.getSizeFrame();
      // box vars carry a quartile prefix, and brushing's all-data prefix inside it
      String[] vars = Arrays.stream(elem.getVars())
         .map(var -> GraphUtil.getOriginalCol(BoxDataSet.getBaseName(var)))
         .toArray(String[]::new);

      return !info.isSizeChanged(vars) && (size == null || size.getField() == null);
   }

   /**
    * Check if a modern bar keeps its thickness to 3-32px. A size the author set or a size
    * binding decides the width instead, except that an interval is clamped with a size binding.
    */
   private boolean isWidthClamped(IntervalElement elem, int chartType) {
      SizeFrame size = elem.getSizeFrame();

      return !GraphTypes.isFunnel(chartType) && !GraphTypes.is3DBar(chartType) &&
         !isAuthorSized(elem) &&
         (GraphTypes.isInterval(chartType) || size == null || size.getField() == null);
   }

   /**
    * Check if the author changed the size of an element's measures.
    */
   private boolean isAuthorSized(GraphElement elem) {
      // brushing, waterfall-total and interval vars carry a prefix on the measure name
      String[] vars = (elem == null) ? new String[0] :
         Arrays.stream(elem.getVars()).map(GraphGenerator::getMeasureName).toArray(String[]::new);
      return info.isSizeChanged(vars);
   }

   /**
    * Get the measure name of a var, with its prefixes stripped in any nesting order (a brushed
    * waterfall Total is __sum____all__).
    */
   private static String getMeasureName(String var) {
      String prev;

      do {
         prev = var;
         var = GraphUtil.getOriginalCol(var);
      }
      while(var != null && !var.equals(prev));

      return var;
   }

   // a modern chart draws the frame colour as is, so the mark equals the Color tile; only classic
   // and report-engine charts darken the line family
   private boolean keepsPaletteBrightness(GraphElement elem) {
      return vizContext.modern;
   }

   private void setColorFrameBrightness(GraphElement elem, ColorFrame frame, ColorFrame color0) {
      boolean hasColorValueColorFrame = frame instanceof ColorValueColorFrame ||
         frame instanceof CompositeVisualFrame &&
            ((CompositeVisualFrame) frame).getFrames(ColorValueColorFrame.class)
               .findAny().isPresent();

      // color frames used by elements can be shared so we need to set the
      // brightness individually so bar color legend won't be changed because
      // there is a line element on the chart. (52863)
      if(color0 instanceof MultiMeasureColorFrame && !GraphTypeUtil.isScatterMatrix(info)) {
         ShapeFrame shapes = getShapeFrame(elem);
         boolean imageShape = shapes.getField() == null &&
            shapes.getShape(elem.getVar(0)) instanceof GShape.ImageShape ||
            shapes.getField() != null && shapes.getValues() != null &&
               Arrays.stream(shapes.getValues())
                  .anyMatch(v -> shapes.getShape(v) instanceof GShape.ImageShape);

         if(!imageShape) {
            ((MultiMeasureColorFrame) color0).setBrightness(elem.getVar(0), 0.75);
         }
      }
      else if(!hasColorValueColorFrame) {
         color0.setBrightness(0.75);
      }
   }

   /**
    * Init graph element text.
    * @param elem, the graph element need to add dimensions.
    */
   private void initElementTextID(GraphElement elem, int chartType) {
      Map<String, String> localMap = ((AbstractChartInfo) info).getLocalMap();
      localMap = localMap == null ? new HashMap<>() : localMap;
      VisualFrame color = elem.getColorFrame();
      VisualFrame shape = GraphTypeUtil.supportsFrame(chartType,
                                                      getShapeFrame(elem), desc.getPlotDescriptor()) ? elem.getShapeFrame() :
         elem.getTextureFrame();
      VisualFrame size = elem.getSizeFrame();
      String colorTitle = localMap.get("Color Legend Axis Title");
      String shapeTitle = localMap.get("Shape Legend Axis Title");
      String sizeTitle = localMap.get("Size Legend Axis Title");

      if(color != null && colorTitle != null) {
         if(Tool.localizeTextID(colorTitle) != null) {
            color.getLegendSpec().setTitle(Tool.localize(colorTitle));
         }
      }

      if(shape != null && shapeTitle != null) {
         if(Tool.localizeTextID(shapeTitle) != null) {
            shape.getLegendSpec().setTitle(Tool.localize(shapeTitle));
         }
      }

      if(size != null && sizeTitle != null) {
         if(Tool.localizeTextID(sizeTitle) != null) {
            size.getLegendSpec().setTitle(Tool.localize(sizeTitle));
         }
      }
   }

   /**
    * Fix the size frame.
    * @param frame the legend frame need to init size value.
    * @param chartType the specified chart type.
    * @param elem the specified graph element that the frame set for, if the
    * frame is original size frame, the elem will be null.
    */
   private VisualFrame fixSizeFrame(VisualFrame frame, int chartType, GraphElement elem) {
      if(frame == null) {
         return frame;
      }

      if(GraphTypes.isInterval(chartType) && frame instanceof LinearSizeFrame) {
         LinearSizeFrame linear = (LinearSizeFrame) frame;
         // a modern interval draws half its slot
         linear.setSmallest(vizContext.modern && !isAuthorSized(elem) ?
                               linear.getLargest() : linear.getLargest() - 1);
         return frame;
      }

      if(info.isSizeChanged((elem != null) ? elem.getVars() : new String[0])) {
         return frame;
      }

      SizeFrame sframe = (SizeFrame) frame;
      ShapeFrame shape = elem == null ? null : elem.getShapeFrame();
      AestheticRef sref = info.getSizeField();

      if(sref != null) {
         SizeFrame size = (SizeFrame) sref.getVisualFrame();

         if(size != null) {
            fixSizeFrameValues(elem, chartType, shape, size);
         }
      }

      fixSizeFrameValues(elem, chartType, shape, sframe);
      fixAggregatesSizeFrame(elem, chartType);

      return sframe;
   }

   /**
    * Fix size frame of the aggregates of the chart.
    */
   private void fixAggregatesSizeFrame(GraphElement elem, int globalChartType) {
      ChartRef[] xrefs = info.getXFields();
      ChartRef[] yrefs = info.getYFields();

      for(int i = 0; i < xrefs.length; i++) {
         if(xrefs[i] instanceof VSChartAggregateRef) {
            fixAggregateSizeFrame((VSChartAggregateRef) xrefs[i],
                                  elem, globalChartType);
         }
      }

      for(int i = 0; i < yrefs.length; i++) {
         if(yrefs[i] instanceof VSChartAggregateRef) {
            fixAggregateSizeFrame((VSChartAggregateRef) yrefs[i],
                                  elem, globalChartType);
         }
      }
   }

   /**
    * Fix size frame of a aggregate of the chart.
    */
   private void fixAggregateSizeFrame(VSChartAggregateRef agg,
                                      GraphElement elem, int globalChartType)
   {
      if(agg == null) {
         return;
      }

      if(agg.isSizeChanged()) {
         return;
      }

      AestheticRef sref = agg.getSizeField();
      SizeFrame frame = agg.getSizeFrame();
      boolean isStatic = true;

      if(sref != null && !sref.isEmpty()) {
         frame = (SizeFrame) sref.getVisualFrame();
         isStatic = frame == null;
         frame = isStatic ? agg.getSizeFrame() : frame;
      }

      int chartType = info.isMultiStyles() ? agg.getRTChartType() : globalChartType;
      ShapeFrame shape = agg.getShapeFrame();
      fixSizeFrameValues(elem, chartType, shape, frame);
   }

   /**
    * Fix the size frame's values such as size, largest, smallest.
    */
   private void fixSizeFrameValues(GraphElement elem, int chartType,
      ShapeFrame shape, SizeFrame frame)
   {
      double nsize = 1;
      double min = 1;
      double max = 30;

      switch(chartType) {
      case GraphTypes.CHART_BAR:
      case GraphTypes.CHART_BAR_STACK:
      case GraphTypes.CHART_3D_BAR:
      case GraphTypes.CHART_3D_BAR_STACK:
      case GraphTypes.CHART_WATERFALL:
      case GraphTypes.CHART_INTERVAL:
         // bar defaults to 1/2 of the max size
         nsize = 15;
         min = 10;
         max = 25;
         break;
      case GraphTypes.CHART_DONUT:
         nsize = 15;
         break;
      case CHART_SUNBURST:
      case CHART_TREEMAP:
      case CHART_CIRCLE_PACKING:
      case CHART_ICICLE:
         nsize = 30;
         break;
      case GraphTypes.CHART_PIE:
      case GraphTypes.CHART_3D_PIE:
         // pie defaults to the max size
         nsize = 30;
         break;
      case GraphTypes.CHART_PARETO:
         // bar defaults to 1/2 of the max size
         if(elem == null || elem instanceof IntervalElement) {
            nsize = 15;
            min = 10;
            max = 25;
         }

         break;
      case GraphTypes.CHART_LINE:
      case GraphTypes.CHART_LINE_STACK:
      case GraphTypes.CHART_STEP:
      case GraphTypes.CHART_STEP_STACK:
      case GraphTypes.CHART_JUMP:
         // line defaults to thin line
         nsize = isSparkline() ? 1 : 3;
         max = 15;
         break;
      case GraphTypes.CHART_POINT:
      case GraphTypes.CHART_POINT_STACK:
         if(GraphTypes.isContour(info.getChartType())) {
            nsize = 15;
         }
         else if(shape != null) {
            nsize = getDefaultPointSize(shape);
         }

         max = 15;
         break;
      case GraphTypes.CHART_BOXPLOT:
         nsize = 5;
         break;
      case CHART_GANTT:
         nsize = elem instanceof IntervalElement ? 20 : 9;
         break;
      case GraphTypes.CHART_FUNNEL:
         nsize = 30;
         break;
      case GraphTypes.CHART_SCATTER_CONTOUR:
      case GraphTypes.CHART_MAP_CONTOUR:
         nsize = 15;
         break;
      default:
         max = 15;
         break;
      }

      if(vizContext.modern) {
         max = ModernMarkSizes.largest(chartType, GraphTypeUtil.isWordCloud(info),
                                       GraphTypes.isContour(info.getChartType()), max);
         nsize = ModernMarkSizes.staticSize(chartType, elem, nsize);
      }

      boolean fake = ChangeChartProcessor.isFake(info);

      // force to point type.
      // don't change size for other (e.g. bar) chart types. (56382)
      if(fake && (chartType == GraphTypes.CHART_AUTO || GraphTypes.isPoint(chartType))) {
         nsize = getDefaultPointSize(shape);
         min = 1;
         max = 15;

         if(vizContext.modern) {
            max = ModernMarkSizes.largest(GraphTypes.CHART_POINT, GraphTypeUtil.isWordCloud(info),
                                          GraphTypes.isContour(info.getChartType()), max);
         }
      }

      // for static size frame we should not set smallest and largest,
      // for users could not change the two values
      if(frame instanceof StaticSizeFrame) {
         ((StaticSizeFrame) frame).setSize(nsize, CompositeValue.Type.DEFAULT);

         if(elem != null) {
            SizeFrame frame0 = getSizeFrame(origInfo, elem);

            if(frame0 instanceof StaticSizeFrame) {
               ((StaticSizeFrame) frame0).setSize(nsize, CompositeValue.Type.DEFAULT);
            }
         }
      }
      // stacked measure is similar to StaticSizeFrame when no size binding exist. (50315)
      else if(!(frame instanceof StackedMeasuresSizeFrame) &&
      // interval smallest/largest is set in VSSizeFrameStrategy and shouldn't be changed (50454).
              !GraphTypes.isInterval(chartType))
      {
         frame.setSmallest(min);
         frame.setLargest(max);
      }
   }

   private static double getDefaultPointSize(ShapeFrame shape) {
      if(shape instanceof LinearShapeFrame ||
         // image shape defaults to 16 px
         shape instanceof StaticShapeFrame &&
         ((StaticShapeFrame) shape).getShape() instanceof GShape.ImageShape)
      {
         return 3;
      }

      return 1;
   }

   /**
    * Check if this is a Gantt milestone with no shape of its own and no field bound to the shape,
    * which keeps the diamond it is created with.
    */
   private boolean isDefaultGanttMilestone(GraphElement elem) {
      return elem instanceof PointElement && info instanceof GanttChartInfo &&
         ((GanttChartInfo) info).getRTMilestoneField() instanceof ChartAggregateRef milestone &&
         milestone.getShapeFrame() == null && getShapeFrame(elem).getField() == null;
   }

   /**
    * Fix the shape frame for color and size.
    */
   protected void fixShapeFrame(ShapeFrame shape, GraphElement elem) {
      String[] vars = GraphTypeUtil.isScatterMatrix(info)
         ? Arrays.stream(info.getRTXFields()).map(f -> f.getFullName()).toArray(String[]::new)
         : elem.getVars();

      boolean colorChanged = info.isColorChanged(vars) ||
         elem.getColorFrame() instanceof LinearColorFrame ||
         elem.getColorFrame() instanceof CategoricalFrame &&
            // don't apply color if there is no binding (54618)
            elem.getColorFrame().getVisualField() != null;
      double alpha = desc.getPlotDescriptor().getAlpha();
      boolean alphaChanged = alpha >= 0 && alpha < 1;
      boolean applySize = info.isSizeChanged(vars) ||
         elem.getSizeFrame() instanceof LinearSizeFrame ||
         elem.getSizeFrame() instanceof CategoricalSizeFrame &&
            elem.getSizeFrame().getVisualField() != null;
      boolean applyColor = isApplyColor(elem, colorChanged, alphaChanged) || adata != null;

      // shape frame may be shared and changing applySize should be applied individually. (59288)
      // if this is a shape frame created in VSShapeFrameStrategy.createCombinedFrame(),
      // it has a shape for each measure and it should be shared (since each shape is modified
      // individually so sharing won't cause the change to impact each other). we check for
      // getField() to identify that case. (59518)
      if(shape instanceof CategoricalFrame && shape.getField() != null && (applyColor || applySize)) {
         shape = (ShapeFrame) shape.clone();
      }

      elem.setShapeFrame(shape);

      // if text is defined and the user didn't set any shape, show text
      // only in a table like display
      if(preferWordCloud(shape, elem)) {
         StaticShapeFrame frame = (StaticShapeFrame) shape;
         PointElement point = (PointElement) elem;
         frame.setShape(GShape.NIL);
         point.setFontScale(desc.getPlotDescriptor().getWordCloudFontScale());

         if(info.getRTTextField() instanceof ChartDimensionRef) {
            point.setWordCloud(true);
         }
      }
      else if(shape instanceof StackedMeasuresShapeFrame) {
         setShapeColorSize(elem, ((StackedMeasuresShapeFrame) shape).getDefaultFrame(),
                           colorChanged, alphaChanged, applyColor, applySize);
      }
      else {
         setShapeColorSize(elem, shape, colorChanged, alphaChanged, applyColor, applySize);
      }
   }

   private void setShapeColorSize(GraphElement elem, ShapeFrame shape, boolean colorChanged,
                                  boolean alphaChanged, boolean applyColor, boolean applySize)
   {
      if(shape instanceof StaticShapeFrame) {
         StaticShapeFrame frame = (StaticShapeFrame) shape;
         frame.setShape(fixShape(frame.getShape(), colorChanged, alphaChanged, applyColor,
                                 applySize, elem));
      }
      else if(shape instanceof CategoricalShapeFrame) {
         CategoricalShapeFrame frame = (CategoricalShapeFrame) shape;

         if(frame.getField() != null || elem.getVarCount() == 0 ||
            elem.getVar(0).equals(PairsDataSet.YMEASURE_VALUE))
         {
            // fix the shape in the palette
            for(int i = 0; i < frame.getShapeCount(); i++) {
               fixShapeAt(elem, colorChanged, alphaChanged, applySize, applyColor, frame, i);
            }

            // fix the per value shape
            for(Object val : frame.getValues()) {
               fixShapeFor(elem, colorChanged, alphaChanged, applySize, applyColor, frame, val);
            }
         }
         // multi-measure frame, should only apply to the shape for the measure. (59238)
         else {
            for(String v : elem.getVars()) {
               fixShapeForMeasure(elem, colorChanged, alphaChanged, applySize, applyColor, frame, v);
            }
         }
      }
   }

   // apply the shape setting for the measure.
   private void fixShapeForMeasure(GraphElement elem, boolean colorChanged, boolean alphaChanged,
                            boolean applySize, boolean applyColor, CategoricalShapeFrame frame,
                            Object val)
   {
      fixShapeFor(elem, colorChanged, alphaChanged, applySize, applyColor, frame, val);
      int idx = (int) frame.getScale().map(val);

      if(idx >= 0) {
         fixShapeAt(elem, colorChanged, alphaChanged, applySize, applyColor, frame, idx);
      }
   }

   // apply the shape setting for the value in categorical scale.
   private void fixShapeFor(GraphElement elem, boolean colorChanged, boolean alphaChanged,
                            boolean applySize, boolean applyColor, CategoricalShapeFrame frame,
                            Object val)
   {
      if(frame.isStatic(val)) {
         GShape shp = frame.getShape(val);

         shp = fixShape(shp, colorChanged, alphaChanged, applyColor, applySize, elem);
         frame.setShape(val, shp);
      }
   }

   // apply the shape setting for the shape at the specific idx.
   private void fixShapeAt(GraphElement elem, boolean colorChanged, boolean alphaChanged,
                           boolean applySize, boolean applyColor, CategoricalShapeFrame frame,
                           int idx)
   {
      GShape shp = frame.getShape(idx);

      shp = fixShape(shp, colorChanged, alphaChanged, applyColor, applySize, elem);
      frame.setShape(idx, shp);
   }

   private boolean isApplyColor(GraphElement elem, boolean colorChanged, boolean alphaChanged) {
      boolean applyColor = colorChanged || alphaChanged;

      // check for brushing/highlight
      if(!applyColor) {
         ColorFrame colors = elem.getColorFrame();

         Color[] palette = VSChartPaletteDefaults.staticPalette(vizContext);

         if(colors instanceof MultiMeasureColorFrame) {
            // apply color to image icon if there are more than one color
            // (e.g. for multiple measure)
            applyColor = colors.getScale().getValues().length > 1 &&
               hasSharedImageShapeWithDifferentColors(info, (MultiMeasureColorFrame) colors);

            if(!applyColor) {
               if(info.isMultiAesthetic()) {
                  // or if color has changed.
                  applyColor = !colors.getColor(elem.getVar(0)).equals(palette[0]);
               }
               else {
                  // must cast to MultiMeasureColorFrame to call getColor(int), otherwise it
                  // would call getColor(Object) instead.
                  MultiMeasureColorFrame mcolors = (MultiMeasureColorFrame) colors;
                  int measureIdx = (int) colors.getScale().map(elem.getVar(0));
                  // if not multi-style, the measures are assigned a color from the palette
                  // (on combined-color-pane) for their corresponding index, so we compare
                  // the color with the color at that index. (59286)
                  applyColor = !mcolors.getColor(measureIdx)
                     .equals(palette[measureIdx % palette.length]);
               }
            }
         }
         else if(colors instanceof CompositeColorFrame) {
            CompositeColorFrame cframe = (CompositeColorFrame) colors;

            for(int i = 0; i < cframe.getFrameCount(); i++) {
               ColorFrame frame = (ColorFrame) cframe.getFrame(i);

               if(frame instanceof HLColorFrame || frame instanceof CompanionBrushColorFrame) {
                  applyColor = true;
                  break;
               }
            }
         }
      }
      return applyColor;
   }

   private boolean hasSharedImageShapeWithDifferentColors(ChartInfo info,
                                                          MultiMeasureColorFrame colors)
   {
      boolean multiColor = colors.getMeasures().stream().map(m -> colors.getColor(m))
         .collect(Collectors.toSet()).size() > 1;

      if(multiColor && info.isMultiStyles()) {
         List<ShapeFrame> shapes = Arrays.stream(info.getModelRefs(false))
            .filter(a -> a instanceof ChartAggregateRef)
            .map(a -> (ChartAggregateRef) a)
            .filter(a -> isPoint(a.getRTChartType()) && a.getRTShapeField() == null)
            .map(a -> a.getShapeFrame()).collect(Collectors.toList());

         int count = 0;
         Set images = new HashSet();

         for(ShapeFrame f : shapes) {
            if(f instanceof StaticShapeFrame &&
               ((StaticShapeFrame) f).getShape() instanceof GShape.ImageShape)
            {
               GShape.ImageShape img = (GShape.ImageShape) ((StaticShapeFrame) f).getShape();
               count++;
               images.add(img.getImageId());
            }
         }

         // if more than one images shape sharing the same image.
         return count > 1 && images.size() == 1;
      }

      return false;
   }

   private boolean preferWordCloud(ShapeFrame shape, GraphElement elem) {
      boolean xyMeasureMatch = xmeasures.size() == 0 && ymeasures.size() == 1 ||
                               ymeasures.size() == 0 && xmeasures.size() == 1;

      if(!xyMeasureMatch || !fake || !(elem instanceof PointElement) ||
         info.getRTTextField() == null || !(shape instanceof StaticShapeFrame))
      {
         return false;
      }

      DataRef sizeField = info.getRTSizeField();
      boolean noShape = shape.getShape(null) == GShape.NIL;

      return (sizeField != null || sizeField == null && (!info.isSizeChanged() || noShape)) ||
         (!info.isShapeChanged() || noShape);
   }

   /**
    * Fix image shape to not apply resize/color if it's not changed or bound.
    */
   private GShape fixShape(GShape shape, boolean colorChanged, boolean alphaChanged,
                           boolean applyColor, boolean applySize, GraphElement elem)
   {
      if(shape instanceof GShape.ImageShape) {
         GShape.ImageShape shape0 = (GShape.ImageShape) shape.clone();
         shape0.setApplyColor(applyColor);
         shape0.setApplySize(applySize);

         // if the color is not set, ignore the default only (and
         // apply highlight colors).
         // shouldn't ignore the default color if alpha is changed otherwise
         // the alpha will not be applied to not highlighted points
         if(!colorChanged && !alphaChanged) {
            ColorFrame colors = elem.getColorFrame();

            if(colors instanceof CompositeColorFrame) {
               CompositeColorFrame cframe = (CompositeColorFrame) colors;

               for(int i = 0; i < cframe.getFrameCount(); i++) {
                  VisualFrame frame = cframe.getFrame(i);

                  if(frame instanceof StaticColorFrame) {
                     shape0.setIgnoredColor(((StaticColorFrame) frame).getColor());
                     break;
                  }
                  else if(frame instanceof CategoricalColorFrame && frame.getField() == null) {
                     shape0.setIgnoredColor(((CategoricalColorFrame) frame).getColor(
                                               frame.getScale().getValues()[0]));
                     break;
                  }
               }
            }
         }

         return shape0;
      }

      return shape;
   }

   /**
    * Add graph element dimensions.
    * @param element, the graph element need to add dimensions.
    * @param chartType the chart style.
    * @param xname the xvariable name.
    */
   protected void initElementDimension(GraphElement element, int chartType,
                                       String xname, boolean all)
   {
      if(isXConsumed(chartType)) {
         for(int i = 0; i < xdims.size() - 1; i++) {
            element.addDim(xdims.get(i));
         }

         for(int i = 0; i < ydims.size(); i++) {
            element.addDim(ydims.get(i));
         }

         element.addDim(xdims.get(xdims.size() - 1));
      }
      else if(isYConsumed(chartType)) {
         for(int i = 0; i < ydims.size() - 1; i++) {
            element.addDim(ydims.get(i));
         }

         for(int i = 0; i < xdims.size(); i++) {
            element.addDim(xdims.get(i));
         }

         if(ydims.size() > 0) {
            element.addDim(ydims.get(ydims.size() - 1));
         }
      }
      else {
         for(int i = 0; i < xdims.size(); i++) {
            element.addDim(xdims.get(i));
         }

         for(int i = 0; i < ydims.size(); i++) {
            element.addDim(ydims.get(i));
         }

         if(GraphTypes.isRadarOne(info) && info.getRTGroupFields().length == 1) {
            element.addDim(info.getRTGroupFields()[0].getFullName());
         }
      }

      // add measure as dimension for point
      if((GraphTypes.isPoint(chartType) || GraphTypes.isLine(chartType) ||
          GraphTypes.isArea(chartType) || GraphTypes.isScatteredContour(chartType)) &&
         xmeasures.size() > 0 && ymeasures.size() > 0)
      {
         String xmeasure = xname == null ? xmeasures.get(0) : xname;
         String[] vars = element.getVars();
         boolean contained = false;

         // one measure to both x and y
         if(!ymeasures.contains(xmeasure)) {
            for(int i = 0; i < vars.length; i++) {
               if(vars[i].equals(xmeasure)) {
                  contained = true;
                  break;
               }
            }
         }

         if(!contained) {
            if(all) {
               xmeasure = BrushDataSet.ALL_HEADER_PREFIX + xmeasure;
            }

            element.addDim(xmeasure);
         }
      }
   }

   /**
    * Fix stack graph element.
    * @param element, the graph element need to be fix.
    */
   private void fixStackElementScale(GraphElement element) {
      if(element.getDimCount() > 0 && element.getVarCount() > 0) {
         String fld = element.getDim(element.getDimCount() - 1);
         String varfld = element.getVar(element.getVarCount() - 1);
         Object scale = scales.get(varfld);

         if(scale instanceof LinearScale) {
            ScaleRange range = ((LinearScale) scale).getScaleRange();

            // might be a brush range
            if(range instanceof BrushRange) {
               range = ((BrushRange) range).getScaleRange();
            }

            ((StackRange) range).setGroupField(fld);
         }
      }
   }

   /**
    * Fix the waterfall data.
    */
   private void fixWaterfallData(GraphElement bar, String measure) {
      int dcount = bar.getDimCount();
      String[] measures = new String[adata == null ? 1 : 2];

      measures[0] = measure;

      if(adata != null) {
         measures[1] = BrushDataSet.ALL_HEADER_PREFIX + measure;
      }

      int didx = dcount - 1;
      String field = didx < 0 ? null : bar.getDim(didx);
      TextFrame text = getTextFrame(bar);

      SumDataSet data = new SumDataSet(this.data, measures, field);
      this.data = data;

      for(int i = 0; i < bar.getDimCount(); i++) {
         if(bar.getDim(i).startsWith(ChartAggregateRef.DISCRETE_PREFIX)) {
            data.setDimension(bar.getDim(i), true);
         }
      }

      if(text == null) {
         return;
      }

      field = text.getField();

      if(field == null) {
         return;
      }

      field = Tool.replace(field, SumDataSet.ALL_HEADER_PREFIX, "");
      text.setField(SumDataSet.ALL_HEADER_PREFIX + field);
      data.addAllColumn(field);
   }

   private void fixBoxplotData(GraphElement bar, String[] measures) {
      String[] dims = new String[bar.getDimCount()];

      for(int i = 0; i < dims.length; i++) {
         dims[i] = bar.getDim(i);
      }

      BoxDataSet bdata = null;

      if(!(data instanceof BoxDataSet)) {
         bdata = new BoxDataSet(data, dims, measures);
         data = bdata;
      }
      else {
         bdata = (BoxDataSet) data;

         for(String measure : measures) {
            ((BoxDataSet) data).addVar(measure);
         }
      }

      if(bdata.getDataSet() instanceof BrushDataSet) {
         for(String measure : measures) {
            bdata.addVar(BrushDataSet.ALL_HEADER_PREFIX + measure);
         }
      }

      VisualFrame[] frames = {bar.getColorFrame(), bar.getShapeFrame(),
                              bar.getSizeFrame(), bar.getTextFrame(),
                              bar.getTextureFrame(), bar.getLineFrame()};

      for(VisualFrame frame : frames) {
         if(frame != null && frame.getField() != null) {
            if(bdata.indexOfHeader(BoxDataSet.MEDIUM_PREFIX + frame.getField()) >= 0) {
               String col = frame.getField();

               // if measure used in text frame, use the quantile values for text frame
               if(frame instanceof DefaultTextFrame) {
                  bar.setTextFrame(new MultiTextFrame(BoxDataSet.MAX_PREFIX + col,
                                                      BoxDataSet.Q75_PREFIX + col,
                                                      BoxDataSet.MEDIUM_PREFIX + col,
                                                      BoxDataSet.Q25_PREFIX + col,
                                                      BoxDataSet.MIN_PREFIX + col));
               }
               // if measure used in visual frame, use the medium values for visual frame
               else {
                  frame.setField(BoxDataSet.MEDIUM_PREFIX + col);
               }
            }
            else {
               bdata.addDim(frame.getField());
            }
         }
      }
   }

   private void fixIntervalData(GraphElement bar, String[] measures) {
      IntervalDataSet bdata = null;
      VisualFrame size = bar.getSizeFrame();
      String interval = size != null ? size.getField() : null;

      for(String measure : measures) {
         if(!(data instanceof IntervalDataSet)) {
            bdata = new IntervalDataSet(data);
            bdata.addInterval(measure, interval);

            this.data = bdata;
         }
         else {
            bdata = (IntervalDataSet) data;
            bdata.addInterval(measure, interval);
         }

         if(bdata.getDataSet() instanceof BrushDataSet) {
            String allMeasure = BrushDataSet.ALL_HEADER_PREFIX + measure;
            String allInterval = BrushDataSet.ALL_HEADER_PREFIX + interval;
            bdata.addInterval(allMeasure, allInterval);
         }
      }
   }

   /**
    * Get the field of the time axis that targets are drawn against, for a chart whose axis is not
    * a measure on the x/y shelf (a Gantt's). Null if the chart has no such axis.
    */
   protected String getTimeTargetField() {
      return null;
   }

   /**
    * Create guides to implement target.
    */
   private void addTarget(GraphTarget target, int chartType, int index,
                          PlotDescriptor plotdesc)
   {
      boolean statistic = target.getStrategy() != null &&
         !(target.getStrategy().unwrap() == null ||
            target.getStrategy().unwrap() instanceof DynamicLineStrategy);

      // box plot doesn't support statistics
      if(GraphTypes.isBoxplot(chartType) && statistic) {
         return;
      }
      else if(GraphTypes.isGeo(chartType)) {
         return;
      }

      // on a time axis the target is not tied to a measure on the shelf
      String timeField = getTimeTargetField();

      if(timeField != null) {
         // targets outlive a change of chart type, so only draw the ones made for the time axis;
         // a measure's target (a value, a statistic) would land on the dates as meaningless numbers
         if(!GraphTarget.GANTT_TIME_AXIS.equals(target.getField())) {
            return;
         }
      }
      else if(target.getField() != null &&
              !GraphUtil.getMeasuresName(info, true).contains(target.getField()))
      {
         return;
      }

      TargetForm gtf = new TargetForm();

      // never force the target to be in-plot if zoomed
      gtf.setInPlot(plotdesc.isInPlot() && !isZooming());
      TextFormat defaultFmt = target.getTextFormat().getDefaultFormat();
      Format sourceFormat = getDefaultFormat(timeField != null ? timeField : target.getField());
      defaultFmt.setFormat(new XFormatInfo(sourceFormat));
      target.initializeForm(gtf, data, sourceFormat);

      if(timeField != null) {
         // the form finds its scale by field, any of the time axis's fields will do
         gtf.setField(timeField);
         gtf.setMeasure(timeField);
      }
      gtf.setStacked(GraphTypes.isStack(chartType) || GraphTypes.isPareto(chartType));
      gtf.setXFieldTarget(xmeasures.contains(gtf.getField()) && !ymeasures.isEmpty() ||
         xdims.contains(gtf.getField()) || ydims.contains(gtf.getField()));

      // target not supported for stock measures
      if(GraphTypes.isStock(chartType) && ymeasures.contains(gtf.getField())) {
         return;
      }

      // don't support fill for 3D coord
      if(GraphTypeUtil.is3DBar(info)) {
         target.setFillAbove(null);
         target.setFillBelow(null);
         gtf.setFillAbove(null);
         gtf.setFillBelow(null);
         gtf.setInPlot(false); // min-max in 3d coord causes bar to shift
      }
      // target on scatter matrix causes shifting (49654)
      else if(GraphTypeUtil.isScatterMatrix(info)) {
         gtf.setInPlot(false);
      }

      // ignore targets added in script since they can't be changed
      // from the gui
      if(index < desc0.getTargetCount()) {
         gtf.setHint("target.index", index);
      }

      graph.addForm(gtf);
   }

   /**
    * Add trend line.
    */
   private void addTrendLine(PlotDescriptor plotdesc) {
      if(plotdesc.getTrendline() == GraphConstants.NONE) {
         return;
      }

      Map<Object, GraphElement> elemmap = new HashMap<>();

      for(int i = 0; i < graph.getElementCount(); i++) {
         GraphElement elem = graph.getElement(i);

         if("true".equals(elem.getHint("_pareto_"))) {
            continue;
         }

         for(String var : elem.getVars()) {
            elemmap.put(var, elem);
         }
      }

      Set added = new HashSet();
      Set excludedMeasures = plotdesc.getTrendLineExcludedMeasures();
      // in case measure is on both x and y, we plot the trend for y
      List<String> measures = ymeasures.size() > 0 ? ymeasures : xmeasures;

      // create one line per measure to support secondary axis
      for(String measure : measures) {
         if(added.contains(measure) || excludedMeasures.contains(measure)) {
            continue;
         }

         added.add(measure);
         addTrendLineForm(plotdesc, measure, elemmap.get(measure));
      }
   }

   /**
    * Add trend line form.
    */
   private void addTrendLineForm(PlotDescriptor plotdesc, String measure, GraphElement elem) {
      LineForm lineForm = new LineForm();
      lineForm.setLineEquation(getLineEquation(plotdesc.getTrendline()));
      lineForm.setLine(plotdesc.getTrendLineStyle());
      lineForm.setZIndex(GDefaults.TREND_LINE_Z_INDEX);
      lineForm.setInPlot(plotdesc.isInPlot());
      lineForm.setMeasure(measure);
      lineForm.setStackChart(isStackChart(measure));
      // @by ChrisSpagnoli bug1434331259187 2015-6-17
      lineForm.setHint(GraphElement.HINT_CLIP, "true");

      // lines are broken up by dimensions, we should draw one trend line
      // for each data line
      if(elem != null) {
         ColorFrame color = elem.getColorFrame();

         // ignore highlight frame
         if(color instanceof CompositeColorFrame) {
            CompositeColorFrame frame = (CompositeColorFrame) color;

            for(int i = 0; i < frame.getFrameCount(); i++) {
               if(frame.getFrame(i) instanceof CategoricalColorFrame) {
                  color = (ColorFrame) frame.getFrame(i);
                  break;
               }
            }
         }

         // only break into multiple lines by dimension
         if(plotdesc.isTrendPerColor() && color.getField() != null &&
            (color instanceof CategoricalColorFrame || color instanceof StackedMeasuresFrame))
         {
            lineForm.setGroupFields(color.getField());
         }

         lineForm.setColorFrame(color);

         LineFrame lineFrame = elem.getLineFrame();

         // NONE treated as AUTO (which uses the measure line style or 1) since specifying
         // trend line and then make it none is meaningless.
         if(lineForm.getLine() < 0) {
            GLine line = lineFrame != null ? lineFrame.getLine(measure) : null;
            lineForm.setLine(line != null ? line.getStyle() : 1);
         }
      }

      // if no color frame, use static color
      if(!plotdesc.isTrendPerColor() &&
         !Objects.equals(plotdesc.getTrendLineColor(), GDefaults.DEFAULT_TARGET_LINE_COLOR) ||
         lineForm.getColorFrame() == null)
      {
         lineForm.setColor(plotdesc.getTrendLineColor());
      }

      graph.addForm(lineForm);
   }

   /**
    * Add grid lines.
    */
   private void addGridLines(PlotDescriptor plotdesc) {
      if(GraphTypes.isMekko(info.getChartType())) {
         return;
      }

      if(plotdesc.getDiagonalStyle() != GraphConstants.NONE) {
         Object[] tuple1 = {Scale.MIN_VALUE, Scale.MIN_VALUE};
         Object[] tuple2 = {Scale.MAX_VALUE, Scale.MAX_VALUE};
         LineForm lineForm = new LineForm(tuple1, tuple2);
         lineForm.setLine(plotdesc.getDiagonalStyle());
         lineForm.setZIndex(GDefaults.GRIDLINE_Z_INDEX + 1);
         lineForm.setInPlot(false);

         if(plotdesc.getDiagonalColor() != null) {
            lineForm.setColor(plotdesc.getDiagonalColor());
         }

         graph.addForm(lineForm);
      }

      boolean xempty = xdims.size() == 0 && xmeasures.size() == 0;
      boolean yempty = ydims.size() == 0 && ymeasures.size() == 0;
      // don't add quadrant line if x or y is not bound
      boolean quandrant = !yempty && (!xempty || GraphTypes.isGantt(info.getChartType()));

      if(plotdesc.getQuadrantStyle() != GraphConstants.NONE && quandrant) {
         // mid value on a scale
         Scale.Value mid = new MidValue();
         // min value on a scale account of possible rescale
         Scale.Value min2 = new MinValue();
         // max value on a scale account of possible rescale
         Scale.Value max2 = new MaxValue();
         Object[] tuple1 = {mid, min2};
         Object[] tuple2 = {mid, max2};
         Object[] tuple3 = {min2, mid};
         Object[] tuple4 = {max2, mid};
         LineForm[] lines = {new LineForm(tuple1, tuple2), new LineForm(tuple3, tuple4)};

         for(LineForm lineForm : lines) {
            lineForm.setLine(plotdesc.getQuadrantStyle());
            lineForm.setZIndex(GDefaults.GRIDLINE_Z_INDEX + 1);
            lineForm.setHint(GraphElement.HINT_CLIP, "true");
            lineForm.setInPlot(false);

            if(plotdesc.getQuadrantColor() != null) {
               lineForm.setColor(plotdesc.getQuadrantColor());
            }

            graph.addForm(lineForm);
         }
      }
   }

   /**
    * Get line equation.
    */
   private LineEquation getLineEquation(int trendLine) {
      switch(trendLine) {
      case 1:
         return new PolynomialLineEquation.Linear();
      case 2:
         return new PolynomialLineEquation.Quadratic();
      case 3:
         return new PolynomialLineEquation.Cubic();
      case 4:
         return new ExponentialLineEquation();
      case 5:
         return new LogarithmicLineEquation();
      case 6:
         return new PowerLineEquation();
      default:
         throw new MessageException(Catalog.getCatalog().getString(
            "em.common.graph.invalidTrendLine", "" + trendLine),
                                    LogLevel.WARN, true, ConfirmException.INFO);
      }
   }

   /**
    * Get all the measures.
    */
   private HighlightRef[] getHighlightRefs() {
      if(GraphTypeUtil.isScatterMatrix(info)) {
         return new HighlightRef[0];
      }

      if(GraphTypeUtil.isWordCloud(info, true)) {
         AestheticRef text = info.getTextField();

         if(text != null && text.getDataRef() instanceof HighlightRef) {
            return new HighlightRef[] {(HighlightRef) text.getDataRef()};
         }
      }

      ChartRef[] rxrefs = info.getRTXFields();
      ChartRef[] ryrefs = info.getRTYFields();

      if(GraphTypes.isTreemap(info.getRTChartType())) {
         return getHighlightRefs(info.getRTGroupFields());
      }
      else if(GraphTypes.isRelation(info.getRTChartType())) {
         return getHighlightRefs(((RelationChartInfo) info).getRTTargetField(),
                                 ((RelationChartInfo) info).getRTSourceField());
      }
      else if(GraphTypes.isGantt(info.getChartType())) {
         return getHighlightRefs(((GanttChartInfo) info).getRTStartField(),
                                 ((GanttChartInfo) info).getRTEndField(),
                                 ((GanttChartInfo) info).getRTMilestoneField());
      }

      return getHighlightRefs(ArrayUtils.addAll(rxrefs, ryrefs));
   }

   /**
    * Get all the measures.
    */
   private HighlightRef[] getHighlightRefs(ChartRef... refs) {
      if(refs == null) {
         return new ChartAggregateRef[0];
      }

      List<HighlightRef> list = new ArrayList<>();

      for(int i = refs.length - 1; i >= 0; i--) {
         if(refs[i] instanceof HighlightRef &&
            ((HighlightRef) refs[i]).getHighlightGroup() != null)
         {
            list.add(0, (HighlightRef) refs[i]);
         }
      }

      return list.toArray(new HighlightRef[0]);
   }

   /**
    * Check if support show value or not.
    */
   private boolean supportShowValue() {
      return !(this instanceof MergedGraphGenerator) || this instanceof RadarGraphGenerator;
   }

   /**
    * Whether the axis a title sits beside actually draws its labels. Mirrors the expression
    * setupAxisSpec uses for axis.setLabelVisible, max-mode variant included: a title gap resolved
    * off the plain isLabelVisible getter would be wrong in max mode.
    */
   private boolean axisLabelsDrawn(String type) {
      AxisDescriptor axisD = getTitleAxisDescriptor(type);

      if(axisD == null) {
         return false;
      }

      return !maxMode && axisD.isLabelVisible() || maxMode && axisD.isMaxModeLabelVisible();
   }

   /**
    * The axis descriptor behind the band an axis title sits against, taken through
    * getAxisDescriptor(String) - the lookup the scale setup itself funnels into, and the one the UI
    * writes a hidden-labels choice to. A separated chart keeps every axis on its own field and a
    * merged one keeps its dimension axes there, so the chart-level descriptor answers for neither.
    * The field taken is the one whose label the title shows; a facet's remaining bands can carry
    * their own visibility and are not consulted.
    */
   private AxisDescriptor getTitleAxisDescriptor(String type) {
      boolean xconsumed = isXConsumed(getFirstChartType());

      switch(type) {
      case "x":
         if(xconsumed && !xdims.isEmpty()) {
            return getAxisDescriptor(xdims.get(xdims.size() - 1));
         }

         return xmeasures.isEmpty() ? null : getAxisDescriptor(xmeasures.get(0));
      case "x2":
         // the outer x bands, the ones getTitleSpec names on the secondary x title
         if(xdims.size() > (xconsumed ? 1 : 0)) {
            return getAxisDescriptor(xdims.get(0));
         }

         return getAxisDescriptor2();
      case "y":
         if(!ydims.isEmpty()) {
            return getAxisDescriptor(ydims.get(0));
         }

         return ymeasures.isEmpty() ? null : getAxisDescriptor(ymeasures.get(0));
      default:
         return getAxisDescriptor2();
      }
   }

   /**
    * Get title spec.
    */
   private TitleSpec getTitleSpec(TitleDescriptor titleDesc, String type,
                                  boolean abuttingLabelsDrawn)
   {
      TitleSpec tSpec = new TitleSpec();
      String title = titleDesc.getTitle();
      int ctype = getFirstChartType();
      boolean xconsumed = isXConsumed(ctype);
      String label;
      boolean axis2 = !info.isSeparatedGraph() && GraphTypes.supportsSecondaryAxis(ctype);
      Map<String, String> localMap = ((AbstractChartInfo) info).getLocalMap();
      localMap = localMap == null ? new HashMap<>() : localMap;
      String textId = null;

      if(isSparkline()) {
         return tSpec;
      }

      List<String> labels = new ArrayList<>();
      List<String> generated = new ArrayList<>();
      // measures named in the title of this axis
      List<ChartAggregateRef> aggs = new ArrayList<>();

      if(type.equals("x")) {
         if(xdims.size() > 0 && xconsumed) {
            label = getRefLabel(xdims.get(xdims.size() - 1));
            label = xdimlabels.get(label) == null ? label : xdimlabels.get(label);

            if(!isHiddenTitleLabel(label)) {
               labels.add(label);
               generated.add(label);
            }
         }

         for(int i = 0; i < xmeasures.size(); i++) {
            ChartAggregateRef agg = getAggregateRef(xmeasures.get(i));

            if(agg == null || agg.isSecondaryY() && axis2) {
               continue;
            }

            label = getRefLabel(xmeasures.get(i));

            if(!isHiddenTitleLabel(label)) {
               String refLabel = label;
               label = xmeasurelabels.get(label) == null ? label : xmeasurelabels.get(label);
               labels.add(label);
               generated.add(generatedMeasureTitle(xmeasures.get(i), agg, refLabel,
                                                   xmeasurelabels));
               aggs.add(agg);
            }
         }

         textId = localMap.get("X Axis Title");
      }
      else if(type.equals("x2")) {
         if(xdims.size() > 1 || !xconsumed) {
            int last = !xconsumed ? xdims.size() : xdims.size() - 1;

            for(int i = 0; i < last; i++) {
               label = xdims.get(i);

               if(!isHiddenTitleLabel(label)) {
                  label = xdimlabels.get(label) == null ? label : xdimlabels.get(label);
                  labels.add(label);
                  generated.add(label);
               }
            }
         }

         if(axis2) {
            for(int i = xmeasures.size() - 1; i >= 0; i--) {
               ChartAggregateRef agg = getAggregateRef(xmeasures.get(i));

               if(agg == null || !agg.isSecondaryY()) {
                  continue;
               }

               label = getRefLabel(xmeasures.get(i));

               if(!isHiddenTitleLabel(label)) {
                  String refLabel = label;
                  label = xmeasurelabels.get(label) == null ? label : xmeasurelabels.get(label);
                  labels.add(label);
                  generated.add(generatedMeasureTitle(xmeasures.get(i), agg, refLabel,
                                                      xmeasurelabels));
                  aggs.add(agg);
               }
            }
         }

         textId = localMap.get("Secondary X Axis Title");
      }
      else if(type.equals("y")) {
         for(int i = 0; i < ydims.size(); i++) {
            label = ydims.get(i);

            if(!isHiddenTitleLabel(label)) {
               label = ydimlabels.get(label) == null ? label : ydimlabels.get(label);
               labels.add(label);
               generated.add(label);
            }
         }

         for(int i = ymeasures.size() - 1; i >= 0; i--) {
            ChartAggregateRef agg = getAggregateRef(ymeasures.get(i));

            if(agg == null || agg.isSecondaryY() && axis2 || isDonutTotalMeasure(agg)) {
               continue;
            }

            label = getRefLabel(ymeasures.get(i));

            if(!isHiddenTitleLabel(label)) {
               String refLabel = label;
               label = ymeasurelabels.get(label) == null ? label :
                  ymeasurelabels.get(label);
               labels.add(label);
               generated.add(generatedMeasureTitle(ymeasures.get(i), agg, refLabel,
                                                   ymeasurelabels));
               aggs.add(agg);
            }
         }

         textId = localMap.get("Y Axis Title");
      }
      else if(type.equals("y2")) {
         // don't show y2 title if chart doesn't support y2 axis. (57552)
         if(!axis2) {
            return tSpec;
         }

         for(int i = ymeasures.size() - 1; i >= 0; i--) {
            ChartAggregateRef agg = getAggregateRef(ymeasures.get(i));

            if(agg == null || !agg.isSecondaryY()) {
               continue;
            }

            label = getRefLabel(ymeasures.get(i));
            String refLabel = label;
            label = ymeasurelabels.get(label) == null ? label : ymeasurelabels.get(label);
            labels.add(label);
            generated.add(generatedMeasureTitle(ymeasures.get(i), agg, refLabel,
                                                ymeasurelabels));
            aggs.add(agg);
         }

         textId = localMap.get("Secondary Y Axis Title");
      }

      boolean titleOK = labels.size() > 0;

      if((title != null && title.length() > 0) && !isNameOfChangeMeasure(title, aggs) &&
         ((!maxMode && titleDesc.isVisible()) ||
          (maxMode && titleDesc.isMaxModeVisible(vizContext))))
      {
         boolean isfmt  = Pattern.matches(".*\\{[0-9]+\\}.*", title);

         if(isfmt && titleOK) {
            title = java.text.MessageFormat.format(title, labels.toArray());
         }

         tSpec.setLabel(title);

         CompositeTextFormat tfmt = titleDesc.getTextFormat();
         tSpec.setTextSpec(GraphUtil.getTextSpec(tfmt, null, null));

         // a legacy custom title takes only an author's gap, never a stylesheet's
         int customTitleGap = VSChartChromeDefaults.axisTitleGapSource(
            titleDesc.getLabelGap(), titleDesc.hasLabelGapUserValue(), true, vizContext);
         tSpec.setLabelGap(VSChartChromeDefaults.resolveAxisTitleGap(
            customTitleGap, titleDesc.hasLabelGapValue(), abuttingLabelsDrawn, vizContext));
         return tSpec;
      }

      if(titleOK &&
         ((!maxMode && titleDesc.isVisible()) ||
          (maxMode && titleDesc.isMaxModeVisible(vizContext))))
      {
         StringBuilder buffer = new StringBuilder();

         for(int i = 0; i < generated.size(); i++) {
            if(buffer.length() > 0) {
               buffer.append(" / ");
            }

            buffer.append(generated.get(i));
         }

         String titleName = buffer.toString();
         tSpec.setLabel(Tool.localizeTextID(textId) == null ? titleName : Tool.localize(textId));
         tSpec.setHideWhenLonger(vizContext.modern);
         CompositeTextFormat tfmt = titleDesc.getTextFormat();
         tSpec.setTextSpec(GraphUtil.getTextSpec(tfmt, null, null));
      }
      else {
         tSpec.setLabel(null);
      }

      tSpec.setLabelGap(VSChartChromeDefaults.resolveAxisTitleGap(
         titleDesc.getLabelGap(), titleDesc.hasLabelGapValue(), abuttingLabelsDrawn, vizContext));

      return tSpec;
   }

   /**
    * Get a measure's text in a generated title.
    */
   private String generatedMeasureTitle(String measure, ChartAggregateRef agg, String refLabel,
                                        Map<String, String> aliases)
   {
      String text = aliases.get(refLabel) == null ? refLabel : aliases.get(refLabel);

      if(vizContext.modern && GraphTypes.isPoint(GraphTypeUtil.getChartType(measure, info)) &&
         (!(agg instanceof VSAggregateRef) || ((VSAggregateRef) agg).getCaption() == null) &&
         ModernLabelRule.dropsDefaultSum(agg))
      {
         return ModernLabelRule.fieldText(agg);
      }

      return text;
   }

   /**
    * Check if a stored axis title is only the name of a measure that the axis shows as a date
    * comparison change. Such a title would read like the value of the measure, so the title is
    * built from the measure labels instead.
    */
   private boolean isNameOfChangeMeasure(String title, List<ChartAggregateRef> aggs) {
      if(!(info instanceof VSChartInfo) || !((VSChartInfo) info).isAppliedDateComparison()) {
         return false;
      }

      return aggs.stream().anyMatch(
         agg -> agg.getCalculator() instanceof ChangeCalc && agg instanceof VSChartAggregateRef &&
            (agg.getCalculator().getPrefixView() + Tool.localize(title))
               .equals(((VSChartAggregateRef) agg).getCaption()));
   }

   /**
    * Check if this is the internal measure a donut draws its center total from.
    */
   private boolean isDonutTotalMeasure(ChartAggregateRef agg) {
      return info.isDonut() && agg.getName() != null && agg.getName().contains("Total@");
   }

   /**
    * Check if the label should be hidden from title.
    */
   private boolean isHiddenTitleLabel(String label) {
      if(label != null) {
         switch(label) {
         case PairsDataSet.XMEASURE_NAME:
         case PairsDataSet.YMEASURE_NAME:
         case PairsDataSet.XMEASURE_VALUE:
         case PairsDataSet.YMEASURE_VALUE:
            return true;
         }
      }

      return false;
   }

   /**
    * Get displayed measure name in default title.
    */
   protected String getRefLabel(String measure) {
      ChartRef ref = info.getFieldByName(measure, true);
      return (ref != null) ? GraphUtil.getLabel(ref, info.isAggregated()) : measure;
   }

   /**
    * Get the data.
    */
   public DataSet getData() {
      return data;
   }

   /**
    * Get the normal data with brushing.
    */
   public DataSet getNormalData() {
      return odata;
   }

   /**
    * Get the data without brushing.
    */
   public DataSet getAllData() {
      return adata;
   }

   /**
    * Check if all charts are one of the types.
    */
   protected boolean isGraphType(int... types) {
      List<String> measures = new ArrayList<>(xmeasures);
      measures.addAll(ymeasures);

      // fake value
      if(measures.size() == 0) {
         measures.add("value");
      }

      for(int i = 0; i < measures.size(); i++) {
         String name = measures.get(i);
         int ctype = GraphTypeUtil.getChartType(name, info);
         boolean ok = false;

         for(int type : types) {
            if(ctype == type) {
               ok = true;
            }
         }

         if(!ok) {
            return false;
         }
      }

      return true;
   }

   /**
    * Get the first chart type.
    */
   protected int getFirstChartType() {
      List<String> measures = ymeasures.size() > 0 ? ymeasures : xmeasures;

      if(measures.size() == 0) {
         return -1;
      }

      String measure = measures.get(0);
      return GraphTypeUtil.getChartType(measure, info);
   }

   /**
    * Get brush data set.
    * @param adata the data generated without brushing, null if no brushing.
    * @param data the data generated with brushing.
    */
   protected DataSet getBrushDataSet(DataSet adata, DataSet data) {
      if(adata == null) {
         return data;
      }

      prepareForBrushDataSet(data, adata);

      BrushDataSet bdata = new BrushDataSet(adata, data);

      if(GraphTypes.isTreemap(info.getChartType()) || GraphTypes.isRelation(info.getChartType())) {
         // null size skipped in treemap so it's ok to brush if size is aggregate
         // since the brushed dataset would have null for excluded regions
         boolean hasMeasure = info.getSizeField() != null &&
            info.getSizeField().getDataRef() instanceof ChartAggregateRef;

         // if there is no measure, then there is no way to differentiate all data and
         // brushed data. this is a special case for treemap. we just draw the brushed
         // data and ignore the all data here.
         if(!hasMeasure) {
            bdata.setBrushedDataOnly(true);
         }
      }

      return bdata;
   }

   /**
    * Prepare data set before create BrushDataSet.
    */
   protected void prepareForBrushDataSet(DataSet data, DataSet adata) {
      if(data != null) {
         data.removeCalcValues();
      }

      if(adata != null) {
         adata.removeCalcValues();
      }
   }

   /**
    * Get data set.
    * @param data the data set.
    */
   protected DataSet getDataSet(DataSet data) {
      return data;
   }

   /**
    * Get the default rotation.
    */
   private void setDefaultRotation(AxisSpec axis, Scale scale, List<String> dims,
                                   Scale primaryY, boolean xAxis)
   {
      TextSpec spec = axis.getTextSpec();
      String[] fields = scale.getFields();
      int idx = dims.size() - 1;
      String dim = idx < 0 ? null : dims.get(idx);
      data.prepareCalc(dim, null, true);
      scale.getAxisSpec().getTextSpec().setFormat(spec.getFormat());
      scale.init(data);
      Object[] vals = scale.getValues();

      if(isModernLabelAxis(axis, xAxis)) {
         setModernRotation(axis, scale, dims, vals, primaryY, xAxis);
         return;
      }

      // always rotate if inner coord of facet with more than a couple of items
      if(dims.size() > 1) {
         if(fields.length > 0 && dims.get(dims.size() - 1).equals(fields[fields.length - 1])) {
            // if it's CJK, rotate it so the characters are drawn from
            // top-down vertically
            int rotate = (vals.length > 1) ? (isCJK(vals) ? -90 : 90) : 0;
            spec.setRotation(rotate);
         }
         // never rotate outer dimensions
         else {
            spec.setRotation(0);
         }

         return;
      }

      // size of the graph
      int w = (graphSize != null) ? graphSize.width : 1000;
      Format fmt = spec.getFormat();
      int charW = Math.max(GTool.getFontMetrics(spec.getFont()).charWidth('A'), 1);
      int max = 0;
      AxisDescriptor desc = getAxisDescriptor(scale, null);

      for(Object val : vals) {
         String lbl = GTool.format(fmt, val);
         String key = Tool.getDataString(val);
         String alias = desc == null ? null : desc.getLabelAlias(key);
         lbl = alias != null ? alias : lbl;
         max = Math.max(max, lbl.length());
      }

      // subtract left label (rough estimate)
      w -= Math.min(w * 0.1, 50);

      if(vals.length * max > w / charW && max > 1) {
         spec.setRotation(isCJK(vals) ? -90 : 90);
      }
      else {
         spec.setRotation(0);
      }
   }

   // draw compact dates on a date axis of a marked chart, unless the author set a format
   void applyCompactDates(Scale scale, AxisSpec axis, CompositeTextFormat format,
                          String[] fields, boolean inner)
   {
      if(!vizContext.modern || fields == null || fields.length == 0 ||
         CompactDateRule.hasAuthorFormat(format) || CompactDateRule.isDateComparison(info))
      {
         return;
      }

      Locale locale = CompactDateRule.locale();

      // a time axis follows its tick unit, whatever field it shows (a Gantt's is a measure)
      if(scale instanceof TimeScale) {
         setCompactDates(axis, new CompactDates(CompactDates.FROM_SCALE, locale), format, inner);
         return;
      }

      ChartRef ref = info.getFieldByName(fields[0], true);
      ref = ref == null ? info.getFieldByName(ElementVO.getBaseName(fields[0]), true) : ref;

      if(!(ref instanceof XDimensionRef dim) || !dim.isDateTime() ||
         (dim.getRefType() & DataRef.CUBE) != 0)
      {
         return;
      }

      int unit = CompactDateRule.unit(dim.getDateLevel());

      if(unit == TimeScale.HOUR || unit == TimeScale.MINUTE || unit == TimeScale.SECOND) {
         axis.setAbbreviate(true);
         return;
      }

      CompactDates compact = new CompactDates(unit, locale);
      Format full = unit == -1 ? null : compact.full(scale);

      if(full == null) {
         return;
      }

      if(CompactDateRule.inDateOrder(dim)) {
         setCompactDates(axis, compact, format, inner);
      }
      else if(axis.getTextSpec() != null) {
         axis.getTextSpec().setFormat(full);
      }
   }

   // compact dates are cut at the label limit and thinned like other modern labels
   private void setCompactDates(AxisSpec axis, CompactDates compact, CompositeTextFormat format,
                                boolean inner)
   {
      axis.setCompactDates(compact);
      Font font = axis.getTextSpec() == null ? null : axis.getTextSpec().getFont();

      // a facet's outer labels, an author's rotation and wrapped labels keep today's cut
      if(inner && (format == null || format.getRotation() == null) && axis.isTruncate() &&
         axis.getLabelLimit() <= 0 && font != null)
      {
         axis.setLabelLimit(ModernLabelRule.limitPx(font));
      }
   }

   /**
    * Whether the axis takes the modern label rule: a marked chart, labels that may be cut, and
    * no date comparison on an X axis.
    */
   boolean isModernLabelAxis(AxisSpec axis, boolean xAxis) {
      return vizContext.modern && axis.isTruncate() && !isDateComparisonAxis(xAxis);
   }

   // an X axis of a chart with date comparison applied keeps today's label rule
   boolean isDateComparisonAxis(boolean xAxis) {
      return xAxis && CompactDateRule.isDateComparison(info);
   }

   // an inner category Y axis, or the last Y dimension of a chart without measures
   private boolean isYCategories(Scale yscale, boolean inner) {
      String[] flds = yscale.getFields();
      return yscale instanceof CategoricalScale && (inner || fake && flds.length > 0 &&
         !ydims.isEmpty() && flds[0].equals(ydims.get(ydims.size() - 1)));
   }

   // a marked horizontal bar, interval or stack of measures on X against dimensions on Y
   boolean isTopDownBars() {
      return vizContext.modern && !fake && !xmeasures.isEmpty() && ymeasures.isEmpty() &&
         !ydims.isEmpty() && isGraphType(CHART_BAR, CHART_BAR_STACK, CHART_INTERVAL);
   }

   // whether date comparison label lines read bottom-up, as the bars do
   boolean reverseDcLines() {
      return !topDownApplied;
   }

   // a category X axis drawn down the side of a transposed chart
   private boolean isTransposedCategories(RectCoord rect, Scale xscale) {
      return xscale instanceof CategoricalScale &&
         (isRotated(rect) || GTool.getRotation(rect.getCoordTransform()) != 0);
   }

   // set the label limit and, on an X axis, the rotation from the measured labels
   private void setModernRotation(AxisSpec axis, Scale scale, List<String> dims, Object[] vals,
                                  Scale primaryY, boolean xAxis)
   {
      TextSpec spec = axis.getTextSpec();
      String[] fields = scale.getFields();
      boolean inner = dims.size() <= 1 ||
         fields.length > 0 && dims.get(dims.size() - 1).equals(fields[fields.length - 1]);

      // the outer axes of a facet keep flat, uncut labels
      if(!inner) {
         spec.setRotation(0);
         return;
      }

      Font font = spec.getFont();

      if(!xAxis) {
         setModernColumnLimit(axis, scale, dims);
         return;
      }

      double limit = ModernLabelRule.limitPx(font);
      AxisDescriptor desc = getAxisDescriptor(scale, null);
      double widest = 0;

      for(Object val : vals) {
         String lbl = GTool.format(spec.getFormat(), val);
         String alias = desc == null ? null : desc.getLabelAlias(Tool.getDataString(val));
         lbl = alias != null ? alias : lbl;
         widest = Math.max(widest, Math.min(limit, GTool.stringWidth(new String[] { lbl }, font)));
      }

      axis.setLabelLimit(limit);

      if(vals.length == 0) {
         spec.setRotation(0);
         return;
      }

      double slot = estimateAxisLength(primaryY) / panelCount(dims) / vals.length;
      int dimIdx = dims.size() - 1;
      ChartRef ref = dimIdx < 0 ? null : info.getFieldByName(dims.get(dimIdx), true);
      boolean dateOrNumber = ref instanceof XDimensionRef && ((XDimensionRef) ref).isDateTime() ||
         ref != null && XSchema.isNumericType(ref.getDataType());
      spec.setRotation(ModernLabelRule.rotation(dateOrNumber, widest, slot));
   }

   // a category column reads flat and is cut at the column limit
   private void setModernColumnLimit(AxisSpec axis, Scale scale, List<String> dims) {
      String[] fields = scale.getFields();
      TextSpec spec = axis.getTextSpec();
      spec.setRotation(0);

      if(dims.size() <= 1 || fields.length > 0 &&
         dims.get(dims.size() - 1).equals(fields[fields.length - 1]))
      {
         double width = graphSize != null ? graphSize.width : 1000;
         axis.setLabelLimit(ModernLabelRule.columnLimitPx(spec.getFont(), width));
      }
   }

   // the product of the distinct values of the outer dimensions of a facet
   private int panelCount(List<String> dims) {
      int panels = 1;

      for(int i = 0; i < dims.size() - 1; i++) {
         Set<Object> distinct = new HashSet<>();

         if(data.indexOfHeader(dims.get(i)) >= 0) {
            for(int r = 0; r < data.getRowCount(); r++) {
               distinct.add(data.getData(dims.get(i), r));
            }
         }

         panels *= Math.max(1, distinct.size());
      }

      return panels;
   }

   /**
    * Check if the chart type is drawn in a rectangular, non-3D coordinate, where a modern chart
    * lays out the y and y2 titles as a row above the plot. This is the chart type form of
    * VGraph.isLaneCoord, and is the one rule the dialog, the axis length estimate and the layout
    * padding share. The marimekko builds a MekkoCoord, which VGraph.isLaneCoord also accepts.
    * @hidden
    */
   public static boolean isLaneChart(ChartInfo info) {
      return info != null && !GraphTypeUtil.isChartType(
         info, t -> !GraphTypes.isRect(t) || GraphTypes.is3DBar(t));
   }

   // the plot width an X axis draws in: the graph less padding, the Y labels, title and legend
   double estimateAxisLength(Scale primaryY) {
      double width = graphSize != null ? graphSize.width : 1000;
      // the chart's own padding, as the layout uses
      Insets padding = chartPadding != null ? chartPadding
         : VSDensityDefaults.chartPadding(vizContext);
      double length = width - padding.left - padding.right;

      if(primaryY != null) {
         AxisDescriptor ydesc = getAxisDescriptor(primaryY, "y");

         if(!maxMode && ydesc.isLabelVisible() || maxMode && ydesc.isMaxModeLabelVisible()) {
            CompositeTextFormat format = getAxisLabelFormat(ydesc, primaryY.getFields(), false);
            Format fmt = GraphUtil.getFormat(format);
            Font font = GraphUtil.getTextSpec(format, null, null).getFont();
            // a copy, so the real scale's range is not fixed before its options are set
            Scale probe = primaryY instanceof LinearScale ?
               ((LinearScale) primaryY).clone(false) : primaryY.clone();
            probe.init(data);
            double widest = 0;

            for(Object val : probe.getValues()) {
               widest = Math.max(widest,
                                 GTool.stringWidth(new String[] { GTool.format(fmt, val) }, font));
            }

            length -= widest + EST_Y_LABEL_GAP;
         }
      }

      TitlesDescriptor titles = desc.getTitlesDescriptor();
      TitleDescriptor ytitle = titles == null ? null : titles.getYTitleDescriptor();

      // the y title of a modern chart is a row above the plot, it takes no width
      if(ytitle != null && (maxMode ? ytitle.isMaxModeVisible(vizContext) : ytitle.isVisible()) &&
         !(vizContext.modern && isLaneChart(info)))
      {
         length -= EST_Y_TITLE_BAND;
      }

      if(hasSideLegend()) {
         length -= EST_SIDE_LEGEND_SHARE * width;
      }

      return Math.max(length, 1);
   }

   // whether a legend is drawn at the left or right of the plot
   private boolean hasSideLegend() {
      LegendsDescriptor legends = desc.getLegendsDescriptor();

      if(legends == null || legends.getLayout() != LegendsDescriptor.LEFT &&
         legends.getLayout() != LegendsDescriptor.RIGHT)
      {
         return false;
      }

      return legendDrawn(info.getColorField(), legends.getColorLegendDescriptor()) ||
         legendDrawn(info.getShapeField(), legends.getShapeLegendDescriptor()) ||
         legendDrawn(info.getSizeField(), legends.getSizeLegendDescriptor());
   }

   private boolean legendDrawn(AestheticRef field, LegendDescriptor legend) {
      return field != null && legend != null &&
         (maxMode ? legend.isMaxModeVisible() : legend.isVisible());
   }

   // apply scale format to merge dates cell.
   private void setDcFormat(Scale scale, AxisSpec axis) {
      scale.init(data);
      Object[] vals = scale.getValues();
      TextSpec spec = axis.getTextSpec();
      Format fmt = spec.getFormat();

      AxisDescriptor axisD = getAxisDescriptor(scale, null);
      CompositeTextFormat format = getAxisLabelFormat(axisD, scale.getFields(), false);
      XFormatInfo defaultFormat = format.getDefaultFormat().getFormat();
      XFormatInfo userFormat = format.getUserDefinedFormat().getFormat();
      boolean userChangeFormat = !userFormat.isEmpty() && !Tool.equals(defaultFormat, userFormat);

      for(Object val : vals) {
         if(val instanceof DCMergeDatesCell) {
            ((DCMergeDatesCell) val).setFormat(fmt, userChangeFormat);
         }
      }
   }

   /**
    * Check if the values contains CJK characters.
    */
   private boolean isCJK(Object[] vals) {
      for(Object val : vals) {
         if(GTool.isCJK(val + "")) {
            return true;
         }
      }

      return false;
   }

   /**
    * Get the chart info used for the chart generation.
    */
   public ChartInfo getChartInfo() {
      return info;
   }

   /**
    * Get fixed dataset.
    */
   protected DataSet getFixedDataSet(ChartInfo info, DataSet data, boolean all) {
      return data;
   }

   /**
    * Get fixed chart info.
    */
   protected ChartInfo getFixedInfo(ChartInfo info, DataSet data) {
      return info;
   }

   /**
    * Check if graph should be drawn as sparkline.
    */
   private boolean isSparkline() {
      return desc.isSparkline() &&
         isGraphType(GraphTypes.CHART_BAR, GraphTypes.CHART_BAR_STACK,
                     GraphTypes.CHART_LINE, GraphTypes.CHART_LINE_STACK,
                     CHART_STEP, GraphTypes.CHART_STEP_AREA,
                     CHART_STEP_STACK, GraphTypes.CHART_STEP_AREA_STACK,
                     CHART_JUMP,
                     GraphTypes.CHART_AREA, GraphTypes.CHART_AREA_STACK,
                     // text only point used together as sparkline total
                     GraphTypes.CHART_POINT, GraphTypes.CHART_POINT_STACK,
                     GraphTypes.CHART_INTERVAL);
   }

   /**
    * Fix value order comparer, for brushing target chart, measure header does
    * not contains enough data, fix value column to all measure header.
    */
   private void fixComparer() {
      boolean stack = isStackedGraph();

      for(int i = 0; i < data.getColCount(); i++) {
         String col = data.getHeader(i);
         Comparator comp = data.getComparator(col);

         if(comp instanceof ValueOrderComparer) {
            ValueOrderComparer vocomp = (ValueOrderComparer) comp;

            if(isBrusingTarget()) {
               String vcol = vocomp.getValueCol();

               if(!vcol.contains(BrushDataSet.ALL_HEADER_PREFIX)) {
                  vcol = BrushDataSet.ALL_HEADER_PREFIX + vcol;
                  vocomp.setValueCol(vcol);
               }
            }

            if(stack) {
               vocomp.setFormula(new SumFormula());
            }
         }
      }
   }

   /**
    * Merge the alias into legend.
    */
   private void setLegendProperties(VisualFrame frame, LegendDescriptor desc) {
      LegendSpec legend = frame.getLegendSpec();
      String fld = frame.getField();
      legend.setTitleVisible(desc.isTitleVisible());
      legend.setSymbolSize(desc.getSymbolSize());
      legend.setSymbolRoundCorners(VSChartChromeDefaults.resolveSymbolRoundCorners(
         desc.isSymbolRoundCorners(), vizContext));
      legend.setSymbolDot(VSChartChromeDefaults.resolveSymbolDot(desc.isSymbolDot(), vizContext));

      if(desc.isNotShowNull()) {
         frame.setScaleOption(Scale.NO_NULL);
      }

      if(desc.isIncludeZero()) {
         frame.setScaleOption(frame.getScaleOption() | Scale.ZERO);
         frame.setScale(null);
         szvisitor.initFrame(frame, null);
      }

      TextFrame text = desc.getTextFrame();

      if(desc.getTitle() != null && !"".equals(desc.getTitle())) {
         legend.setTitle(desc.getTitle());
      }

      if(frame.getScale() instanceof LinearScale) {
         ((LinearScale) frame.getScale()).setReversed(false);
      }

      if(!(frame instanceof CategoricalFrame) && (desc.isLogarithmicScale() || desc.isReversed())) {
         Scale scale = desc.isLogarithmicScale() ? new LogScale() : new LinearScale();
         scale.setFields(frame.getField());
         frame.setScale(scale);

         // reversed size scale not supported for treemap.
         if(!GraphTypes.isTreemap(info.getChartType()) || !(frame instanceof SizeFrame)) {
            ((LinearScale) scale).setReversed(desc.isReversed());
         }
      }

      if(text == null) {
         return;
      }

      DefaultTextFrame text1 = (DefaultTextFrame) legend.getTextFrame();

      if(text1 == null) {
         legend.setTextFrame(text);
         return;
      }

      for(Object key : text.getKeys()) {
         text1.setText(key, text.getText(key));
      }
   }

   /**
    * Prepare data set with inner dim.
    */
   private static void prepareDataSet(ChartInfo info, DataSet data,
                                      DataSet adata, ChartDescriptor desc, DateComparisonInfo dateComparison)
   {
      List<XDimensionRef> dims = GraphUtil.getSeriesDimensionsForCalc(info);
      VSDataRef innerFld = (dims.size() > 0) ? dims.get(dims.size() - 1) : null;
      String innerDim = (innerFld != null) ? innerFld.getFullName() : null;
      PlotDescriptor plotdesc = desc.getPlotDescriptor();

      data.removeCalcRows(TimeSeriesRow0.class);
      data.removeCalcValues();

      if(adata != null) {
         adata.removeCalcRows(TimeSeriesRow0.class);
         adata.removeCalcValues();
      }

      boolean timeFilled = false;
      // calc (e.g. previous value) need to be applied to filled in values on time series. (51770)
      boolean hasPreColCalc = Arrays.stream(info.getAggregateRefs())
         .anyMatch(a -> {
            Calculator calc = ((CalculateAggregate) a).getCalculator();
            return calc != null && (calc.getType() == Calculator.CHANGE ||
               calc.getType() == Calculator.VALUE);
         });
      boolean appliedDC = info instanceof VSChartInfo &&
         ((VSChartInfo) info).isAppliedDateComparison();
      // week grouping ("wy") goes across months and filling in intervals causes the result
      // to have gaps. disable time series as the usefulness is questionable. (64055)
      boolean mixedInterval = appliedDC && dateComparison != null &&
         dateComparison.getInterval().getGranularity() == DateComparisonInfo.WEEK;

      if((plotdesc.isFillTimeGap() || hasPreColCalc) && innerFld != null &&
         GraphUtil.shouldFillTimeGap(info) && !mixedInterval)
      {
         XDimensionRef dim = (XDimensionRef) innerFld;

         if(isDate(dim) && dim.isTimeSeries()) {
            // @by stephenwebster, For bug1402949727054
            // Filling time series gap for bars is new.
            // Existing interfaces do not support setting this option,
            // but you can in script.  Filling a gap with a zero does not
            // make sense for bar graphs as you would end up with a zero size
            // section of bar.  I believe it is better not to show it.
            // The primary use case for this is for running totals
            // and it is a little bit of a stretch from the current implementation
            boolean bar = GraphTypeUtil.isChartType(info, appliedDC, type ->
               GraphTypes.isBar(type) || GraphTypes.is3DBar(type));

            // don't fill zero if fill-zero is not explicitly specified. (57350)
            Object missval = plotdesc.isFillTimeGap() && plotdesc.isFillZero() ? 0 : null;
            missval = bar && missval == null ? 1 : missval;

            int dtype = getDateType(data, innerDim);
            TimeSeriesRow rows = new TimeSeriesRow0(innerDim, dtype, missval, info);

            // calc (e.g. previous value) need to be applied to filled in values on time series.
            // so we should have the rows added before processColCalc. (51770)
            // don't calculate missing value if it's filled. (51913)
            rows.setPreColumn(hasPreColCalc);
            rows.setGroupFields(getGroupFields(data, innerDim));
            rows.setOuterFields(getOuterFields(info, data, innerDim));
            data.addCalcRow(rows);
            timeFilled = true;

            if(adata != null) {
               adata.addCalcRow(rows);
            }
         }
      }

      Set changeCalcFields = new HashSet();

      for(DataSet dset : new DataSet[] {data, adata}) {
         if(dset != null) {
            List<CalcColumn> allcalcs = dset.getCalcColumns();

            for(CalcColumn calcCol : allcalcs) {
               if(calcCol instanceof ChangeColumn) {
                  changeCalcFields.add(((ChangeColumn) calcCol).getDim());
               }

               if(calcCol instanceof AbstractColumn) {
                  ((AbstractColumn) calcCol).setDimensions(dims);
                  ((AbstractColumn) calcCol).setInnerDim(innerDim);
               }
            }
         }
      }

      // if an aesthetic field (e.g. year) is used for change comparison (e.g. from previous year),
      // we fill the ranges so the comparisons are uniform. for example, if a product has
      // comparison between 2018 and 2019, and one has no data for 2019, we should still compare
      // 2018 and 2019 (assume 0).
      if(!timeFilled && GraphUtil.shouldFillTimeGap(info) && !mixedInterval) {
         for(AestheticRef aRef : info.getAestheticRefs(true)) {
            if(aRef != null && aRef.getRTDataRef() instanceof XDimensionRef) {
               XDimensionRef dim = (XDimensionRef) aRef.getRTDataRef();
               String dateCol = dim.getFullName();

               // this is only applied if as time series
               if(isDate(dim) && changeCalcFields.contains(dateCol)) {
                  int dtype = getDateType(data, dim.getFullName());

                  TimeSeriesRow rows = new TimeSeriesRow0(dateCol, dtype, 0, info);
                  rows.setGroupFields(getGroupFields(data, dateCol));
                  rows.setOuterFields(getOuterFields(info, data, dateCol));
                  rows.setPreColumn(true);
                  rows.setGlobalRange(true);
                  data.addCalcRow(rows);

                  if(adata != null) {
                     adata.addCalcRow(rows);
                  }
                  break;
               }
            }
         }
      }

      if(data != null) {
         data.prepareCalc(innerDim, null, true);
      }

      if(adata != null) {
         // not prepare all data calc here, the field scale is not ready
         // adata.prepareCalc(innerDim, null);
      }
   }

   /**
    * Find all the dims other than the inner dim.
    */
   private static String[] getGroupFields(DataSet data, String innerDim) {
      Set<String> dims = new HashSet<>();

      for(int i = 0; i < data.getColCount(); i++) {
         String hdr = data.getHeader(i);

         if(hdr != null && !data.isMeasure(hdr) && !hdr.equals(innerDim)) {
            dims.add(hdr);
         }
      }

      return dims.toArray(new String[0]);
   }

   /**
    * Find all the outer dims.
    */
   private static String[] getOuterFields(ChartInfo info, DataSet data,
                                          String innerDim)
   {
      Set<String> dims = new HashSet<>();
      ChartRef[][] rfields = { info.getRTXFields(), info.getRTYFields() };

      for(ChartRef[] fields : rfields) {
         for(ChartRef ref : fields) {
            String hdr = ref.getFullName();

            if(hdr != null && !data.isMeasure(hdr) && !hdr.equals(innerDim)) {
               dims.add(hdr);
            }
         }
      }

      return dims.toArray(new String[0]);
   }

   /**
    * Create a fake dimension and add to dataset and scale.
    */
   DataSet createFakeDimension(DataSet data) {
      ExpandableDataSet eset = new ExpandableDataSet(data);

      eset.addDimension("Dimension", null);
      scales.put("Dimension", new CategoricalScale("Dimension"));
      return eset;
   }

   /**
    * Set the min/max pre-reverse.
    */
   private void setMin(LinearScale linear, Number min) {
      if(linear.isReversed()) {
         linear.setMax(min);
      }
      else {
         linear.setMin(min);
      }
   }

   /**
    * Set the min/max pre-reverse.
    */
   private void setMax(LinearScale linear, Number max) {
      if(linear.isReversed()) {
         linear.setMin(max);
      }
      else {
         linear.setMax(max);
      }
   }

   /**
    * Check the validity.
    */
   protected boolean checkValidity() {
      return info.isMultiStyles() ? checkValidityMulti() : checkValidityGlobal();
   }

   /**
    * Check the validity.
    * @return true if valid, false invalid (no warn for better user experience).
    * It will throw exception to warn user when serious problem found.
    */
   private boolean checkValidityMulti() {
      // check if supports inverted
      if(ymeasures.size() == 0) {
         for(int i = 0; i < xmeasures.size(); i++) {
            String xname = xmeasures.get(i);
            int ctype = GraphTypeUtil.getChartType(xname, info);

            if(!GraphTypes.supportsInvertedChart(ctype)) {
               throw new MessageException(Catalog.getCatalog().getString(
                  "em.common.graph.invalidTypeFound",
                  GraphTypes.getDisplayName(ctype)), LogLevel.WARN, false, ConfirmException.INFO);
            }
         }
      }

      // check if x has more than measures when y as measure
      if(ymeasures.size() > 0 && xmeasures.size() > 1) {
         throw new MessageException(Catalog.getCatalog().getString(
            "em.common.graph.tooManyXMeasure"), LogLevel.WARN, false,
                                    ConfirmException.INFO);
      }

      // check if both x and y have measures
      if(xmeasures.size() > 0 && ymeasures.size() > 0 && !isXYSupported()) {
         throw new MessageException(Catalog.getCatalog().getString(
            "em.common.graph.XYNotSupported"), LogLevel.INFO, false,
                                    ConfirmException.INFO);
      }

      int ctype = getFirstChartType();
      List measures = ymeasures.size() > 0 ? ymeasures : xmeasures;

      // check if the chart types are compatible
      for(int i = 0; i < measures.size(); i++) {
         String measure = (String) measures.get(i);
         ctype = GraphTypeUtil.getChartType(measure, info);

         for(int j = i + 1; j < measures.size(); j++) {
            String measure2 = (String) measures.get(j);
            int ctype2 = GraphTypeUtil.getChartType(measure2, info);

            if(!GraphTypes.isCompatible(ctype, ctype2)) {
               throw new MessageException(Catalog.getCatalog().getString(
                  "em.common.graph.incompatibleTypes",
                  GraphTypes.getDisplayName(ctype),
                  GraphTypes.getDisplayName(ctype2)), LogLevel.WARN, false, ConfirmException.INFO);
            }
         }
      }

      // binding more than one measure is not allowed for waterfall chart
      if(ctype == GraphTypes.CHART_WATERFALL && ymeasures.size() > 1) {
         throw new MessageException(Catalog.getCatalog().getString(
                "em.common.graph.measureForWaterfall"), LogLevel.WARN, false,
                                    ConfirmException.INFO);
      }

      return true;
   }

   /**
    * Check the validity.
    * @return true if valid, false invalid (no warn for better user experience).
    * It will throw exception to warn user when serious problem found.
    */
   private boolean checkValidityGlobal() {
      int ctype = getChartType();

      // check if supports inverted
      if(ymeasures.size() == 0 && xmeasures.size() > 0 &&
         !GraphTypes.supportsInvertedChart(ctype))
      {
         throw new MessageException(Catalog.getCatalog().getString(
            "em.common.graph.invalidTypeFound",
            GraphTypes.getDisplayName(ctype)), LogLevel.WARN, false, ConfirmException.INFO);
      }

      // check if both x and y have measures
      if(xmeasures.size() > 0 && ymeasures.size() > 0 &&
         !GraphTypes.isPoint(ctype) && !GraphTypes.isLine(ctype) &&
         !GraphTypes.isScatteredContour(ctype))
      {
         throw new MessageException(Catalog.getCatalog().getString(
            "em.common.graph.XYNotSupported"), LogLevel.INFO, false,
                                    ConfirmException.INFO);
      }

      // binding more than one measure is not allowed for waterfall chart
      if(ctype == GraphTypes.CHART_WATERFALL && ymeasures.size() > 1) {
         throw new MessageException(Catalog.getCatalog().getString(
                "em.common.graph.measureForWaterfall"), LogLevel.INFO, false,
                                    ConfirmException.INFO);
      }

      return true;
   }

   /**
    * Check if measure on both X and Y is supported.
    */
   private boolean isXYSupported() {
      return isGraphType(GraphTypes.CHART_POINT, GraphTypes.CHART_LINE,
                         CHART_STEP, CHART_JUMP, GraphTypes.CHART_STEP_AREA,
                         CHART_STEP_STACK, GraphTypes.CHART_STEP_AREA_STACK,
                         GraphTypes.CHART_LINE_STACK, GraphTypes.CHART_AREA,
                         GraphTypes.CHART_AREA_STACK, GraphTypes.CHART_SCATTER_CONTOUR,
                         GraphTypes.CHART_MAP_CONTOUR);
   }

   /**
    * Check if the graph is stacked.
    */
   private boolean isStackedGraph() {
      if(GraphTypeUtil.isWordCloud(info)) {
         return false;
      }

      return isGraphType(GraphTypes.CHART_POINT_STACK,
                         GraphTypes.CHART_BAR_STACK,
                         GraphTypes.CHART_3D_BAR_STACK,
                         GraphTypes.CHART_LINE_STACK,
                         CHART_STEP_STACK,
                         GraphTypes.CHART_STEP_AREA_STACK,
                         GraphTypes.CHART_AREA_STACK);
   }

   /**
    * Get the color frame for the chart.
    * @param elem find the frame for this element or return the global
    * frame if elem is null.
    */
   protected ColorFrame getColorFrame(GraphElement elem) {
      if(elem != null) {
         if(hasStackedMeasures(elem)) {
            ColorFrame color = (ColorFrame) cvisitor.getFrame();

            if(color == null) {
               color = info.getColorFrame();
            }

            StackedMeasuresColorFrame stackedFrame = new StackedMeasuresColorFrame(color);
            setupStackedMeasureFrame(elem, stackedFrame, cvisitor);
            return stackedFrame;
         }

         for(int i = 0; i < elem.getVarCount(); i++) {
            ColorFrame frame = (ColorFrame) cvisitor.getMeasureFrame(elem.getVar(i));

            if(frame != null) {
               return frame;
            }
         }
      }

      ColorFrame color = (ColorFrame) cvisitor.getFrame();

      if(color == null) {
         color = info.getColorFrame();
      }

      return color;
   }

   private static <T extends VisualFrame> void setupStackedMeasureFrame(
      GraphElement elem, StackedMeasuresFrame<T> stackedFrame, VSFrameVisitor cvisitor)
   {
      boolean first = true;

      for(int i = 0; i < elem.getVarCount(); i++) {
         VisualFrame frame = cvisitor.getMeasureFrame(elem.getVar(i));

         if(frame != null) {
            stackedFrame.setFrame(elem.getVar(i), (T) frame);

            // need to apply the legend label format from actual frame. (50342)
            if(first) {
               first = false;
               ((VisualFrame) stackedFrame).setLegendSpec(frame.getLegendSpec());
            }
         }
      }
   }

   /**
    * Get the color frame for the chart.
    */
   protected void setColorFrame(ColorFrame color) {
      cvisitor.setFrame(color);
   }

   /**
    * The up and down colours from the chart's stored frames, which draws() requires.
    */
   private ColorFrame createDirectionColorFrame() {
      AbstractChartInfo chart = (AbstractChartInfo) info;
      Color up = chart.getUpColorFrameWrapper().getColor();
      Color down = chart.getDownColorFrameWrapper().getColor();

      if(info instanceof CandleChartInfo) {
         CandleChartInfo candle = (CandleChartInfo) info;
         return new DirectionColorFrame(up, down, GraphUtil.getName(candle.getRTOpenField()),
                                        GraphUtil.getName(candle.getRTCloseField()));
      }

      return DirectionColorFrame.forWaterfall(up, down);
   }

   /**
    * Set the color frame for the un-brushed (all) data.
    */
   protected void setAllColorFrame(ColorFrame color) {
      this.acolor = color;
   }

   /**
    * @param elem find the frame for this element or return the global
    * frame if elem is null.
    */
   private ShapeFrame getShapeFrame(GraphElement elem) {
      if(elem != null) {
         if(hasStackedMeasures(elem)) {
            ShapeFrame shape = (ShapeFrame) shpvisitor.getFrame();

            if(shape == null) {
               shape = info.getShapeFrame();
            }

            StackedMeasuresShapeFrame stackedFrame = new StackedMeasuresShapeFrame(shape);
            setupStackedMeasureFrame(elem, stackedFrame, shpvisitor);
            return stackedFrame;
         }

         for(int i = 0; i < elem.getVarCount(); i++) {
            ShapeFrame frame = (ShapeFrame) shpvisitor.getMeasureFrame(elem.getVar(i));

            if(frame != null) {
               return frame;
            }
         }
      }

      ShapeFrame shape = (ShapeFrame) shpvisitor.getFrame();

      if(shape == null) {
         shape = info.getShapeFrame();
      }

      return shape;
   }

   /**
    * @param elem find the frame for this element or return the global
    * frame if elem is null.
    */
   private LineFrame getLineFrame(GraphElement elem) {
      if(elem != null) {
         if(hasStackedMeasures(elem)) {
            LineFrame shape = (LineFrame) lnvisitor.getFrame();

            if(shape == null) {
               shape = info.getLineFrame();
            }

            StackedMeasuresLineFrame stackedFrame = new StackedMeasuresLineFrame(shape);
            setupStackedMeasureFrame(elem, stackedFrame, lnvisitor);
            return stackedFrame;
         }

         for(int i = 0; i < elem.getVarCount(); i++) {
            LineFrame frame = (LineFrame)
               lnvisitor.getMeasureFrame(elem.getVar(i));

            if(frame != null) {
               return frame;
            }
         }
      }

      LineFrame shape = (LineFrame) lnvisitor.getFrame();

      if(shape == null) {
         shape = info.getLineFrame();
      }

      return shape;
   }

   /**
    * @param elem find the frame for this element or return the global
    * frame if elem is null.
    */
   private TextureFrame getTextureFrame(GraphElement elem) {
      if(elem != null) {
         if(hasStackedMeasures(elem)) {
            TextureFrame shape = (TextureFrame) tvisitor.getFrame();

            if(shape == null) {
               shape = info.getTextureFrame();
            }

            StackedMeasuresTextureFrame stackedFrame = new StackedMeasuresTextureFrame(shape);
            setupStackedMeasureFrame(elem, stackedFrame, tvisitor);
            return stackedFrame;
         }

         for(int i = 0; i < elem.getVarCount(); i++) {
            TextureFrame frame = (TextureFrame) tvisitor.getMeasureFrame(elem.getVar(i));

            if(frame != null) {
               return frame;
            }
         }
      }

      TextureFrame shape = (TextureFrame) tvisitor.getFrame();

      if(shape == null) {
         shape = info.getTextureFrame();
      }

      return shape;
   }

   /**
    * @param elem find the frame for this element or return the global
    * frame if elem is null.
    */
   private TextFrame getTextFrame(GraphElement elem) {
      if(elem != null) {
         if(hasStackedMeasures(elem)) {
            StackedMeasuresTextFrame stackedFrame =
               new StackedMeasuresTextFrame((TextFrame) txtvisitor.getFrame());
            setupStackedMeasureFrame(elem, stackedFrame, txtvisitor);

            if(stackedFrame.getFrames().size() > 0) {
               return stackedFrame;
            }
         }
         else {
            for(int i = 0; i < elem.getVarCount(); i++) {
               TextFrame frame = (TextFrame) txtvisitor.getMeasureFrame(elem.getVar(i));

               if(frame != null) {
                  return frame;
               }
            }
         }

         // multi aesthetic waterfall, try to get from its base field
         if("true".equals(elem.getHint("_waterfall_"))) {
            for(int i = 0; i < elem.getVarCount(); i++) {
               String var = elem.getVar(i);
               var = Tool.replace(var, SumDataSet.SUM_HEADER_PREFIX, "");
               TextFrame frame = (TextFrame) txtvisitor.getMeasureFrame(var);

               if(frame != null) {
                  String field = frame.getField();

                  if(field != null && !field.startsWith(SumDataSet.ALL_HEADER_PREFIX)) {
                     frame.setField(SumDataSet.ALL_HEADER_PREFIX + field);
                  }

                  return frame;
               }
            }
         }
      }

      return (TextFrame) txtvisitor.getFrame();
   }

   /**
    * Get text frame for the element.
    * @param all true if data without brushing, false otherwise.
    * @return the specified text frame.
    */
   private TextFrame getTextFrame(GraphElement elem, boolean all) {
      TextFrame text = getTextFrame(elem);

      // change column to _all_ for brushing.
      if(!all || text == null ||
         // tree overlay draws highlight node on top and it should use the regular column
         // instead of the _all_ column. (52347, 53614)
         elem instanceof RelationElement && data instanceof BrushDataSet &&
            ((BrushDataSet) data).isBrushedDataOnly())
      {
         return text;
      }

      String field = text.getField();
      boolean measure = data.isMeasure(field);

      if(!measure) {
         return text;
      }

      if(field != null && field.startsWith(SumDataSet.ALL_HEADER_PREFIX)) {
         field = field.substring(SumDataSet.ALL_HEADER_PREFIX.length());
      }

      TextFrame allText = (TextFrame) text.clone();
      allText.setField(BrushDataSet.ALL_HEADER_PREFIX + field);
      return allText;
   }

   /**
    * Find the original size frame for the element.
    */
   private SizeFrame getSizeFrame(GraphElement elem) {
      if(elem != null) {
         if(hasStackedMeasures(elem)) {
            SizeFrame size = (SizeFrame) szvisitor.getFrame();

            if(size == null) {
               size = info.getSizeFrame();
            }

            StackedMeasuresSizeFrame stackedFrame = new StackedMeasuresSizeFrame(size);
            setupStackedMeasureFrame(elem, stackedFrame, szvisitor);
            return stackedFrame;
         }

         for(int i = 0; i < elem.getVarCount(); i++) {
            SizeFrame frame = (SizeFrame) szvisitor.getMeasureFrame(elem.getVar(i));

            if(frame == null) {
               frame = szstrategy.getFrame(elem.getVar(i));
            }

            if(frame != null) {
               return frame;
            }
         }
      }

      SizeFrame size = (SizeFrame) szvisitor.getFrame();

      if(size == null) {
         size = info.getSizeFrame();
      }

      return size;
   }

   /**
    * Find the original size frame.
    */
   private SizeFrame getSizeFrame(ChartInfo info, GraphElement elem) {
      for(int i = 0; i < elem.getVarCount(); i++) {
         ChartRef ref = info.getFieldByName(elem.getVar(i), false);

         if(ref instanceof ChartAggregateRef) {
            return ((ChartAggregateRef) ref).getSizeFrame();
         }
      }

      return info.getSizeFrame();
   }

   /**
    * Looks for any discrete measures, and if found, wraps a dataset in an
    * AliasedColumnDataSet with the discrete column names added.  Otherwise,
    * the discrete measures may not be found in the chart's dataset at runtime.
    * @param orig The original dataset.
    * @param info ChartInfo
    * @return An DataSet with new names added, or, the original DataSet if the
    * chart has no discrete measures.
    */
   private static DataSet getDiscreteMeasureDataSet(DataSet orig, ChartInfo info) {
      return orig;
      /*
      if(orig == null) {
         return orig;
      }

      DataRef[] fields = info.getRTFields();
      Map<String, String> discreteRefMappings = new HashMap<String, String>();

      for(DataRef ref : fields) {
         addDiscreteColMapping(discreteRefMappings, ref);
      }

      return discreteRefMappings.isEmpty() ? orig :
         new AliasedColumnDataSet(orig, discreteRefMappings);
      */
   }

   private static void addDiscreteColMapping(Map<String, String> map, DataRef ref) {
      if(!(ref instanceof ChartAggregateRef)) {
         return;
      }

      ChartAggregateRef cRef = (ChartAggregateRef) ref;

      if(cRef.isDiscrete()) {
         String fullname = GraphUtil.getName(cRef);
         ChartAggregateRef cRefCopy = (ChartAggregateRef) cRef.clone();
         cRefCopy.setDiscrete(false);
         String actualHeader = GraphUtil.getName(cRefCopy);
         map.put(fullname, actualHeader);
      }
   }

   /**
    * For graph with no measure, check if the graph should be inverted.
    */
   protected boolean isInvertedFake(DataSet data) {
      if(ydims.size() > 0 && xdims.size() == 0) {
         return true;
      }

      // stacked point (dot plot) is best drawn horizontally when
      // inside a facet (the height is too short)
      if(xdims.size() > 0 && ydims.size() > 0 && isStackedGraph()) {
         Scale xinner = scales.get(xdims.get(xdims.size() - 1));
         Scale yinner = scales.get(ydims.get(ydims.size() - 1));

         xinner.init(data);
         yinner.init(data);
         return xinner.getMax() < yinner.getMax() * 0.8;
      }

      return false;
   }

   ChartRef findHighlightRef(String[] flds) {
      if(flds == null || flds.length == 0) {
         return null;
      }

      final ChartRef chartRef = (ChartRef)
         // radar-one outer axis is group ref. (57035)
         Arrays.stream(info.getRTFields(true, false, false, GraphTypes.isRadarOne(info)))
            .filter(f -> flds[0].equals(f.getFullName()))
            .findFirst().orElse(null);

      if(chartRef instanceof HighlightRef &&
         (!chartRef.isMeasure() || XSchema.STRING.equals(chartRef.getDataType())) &&
         ((HighlightRef) chartRef).getHighlightGroup() != null)
      {
         return chartRef;
      }

      if(GraphTypes.isRadarOne(info)) {
         AestheticRef textField = info.getTextField();
         DataRef textRef = textField == null ? null : textField.getDataRef();

         if(!(textRef instanceof ChartRef) ||
            !Tool.equals(((ChartRef) textRef).getFullName(), flds[0]) ||
            !(textRef instanceof HighlightRef) ||
            (!((ChartRef) textRef).isMeasure() && !XSchema.STRING.equals(textRef.getDataType())))
         {
            return null;
         }

         return (ChartRef) textRef;
      }

      return null;
   }

   void addHighlightToAxis(AxisSpec axisSpec, String[] flds) {
      final ChartRef chartRef = findHighlightRef(flds);
      final HighlightGroup group = chartRef instanceof HighlightRef ?
         ((HighlightRef) chartRef).getHighlightGroup() : null;

      if(group != null) {
         group.replaceVariables(vars);
         group.setQuerySandbox(querySandbox);

         ColorFrame colorFrame = new AxisHLColorFrame(group, chartRef);
         FontFrame fontFrame = new AxisFontFrame(group);

         axisSpec.setColorFrame(colorFrame);
         axisSpec.setFontFrame(fontFrame);
      }
   }

   // is stack measure checked and applied.
   private boolean hasStackedMeasures(GraphElement elem) {
      return elem != null && elem.getVarCount() > 1 && GraphTypeUtil.isStackMeasures(info, desc);
   }

   protected VSFrameVisitor.FrameInitializer getFrameInitializer() {
      return this::initLegendLabelFormat;
   }

   /**
    * Tell a categorical colour frame the format its legend will show the values in, before its
    * colours are synced. A colour assignment typed as the legend label (e.g. "FY2025") can only
    * be recognised as a pin then; the legend text spec gets the user format later, in
    * processColorLegend.
    */
   protected void initLegendLabelFormat(VisualFrame frame) {
      LegendsDescriptor legends = desc == null ? null : desc.getLegendsDescriptor();

      if(!(frame instanceof CategoricalColorFrame) || legends == null || frame.getField() == null) {
         return;
      }

      LegendDescriptor colorDesc = GraphUtil.getLegendDescriptor(
         info, legends, frame.getField(), Collections.emptyList(), ChartArea.COLOR_LEGEND);
      TextSpec spec = colorDesc == null ? null :
         GraphUtil.getTextSpec(colorDesc.getContentTextFormat(), getDefaultFormat(frame), null);
      frame.setLabelFormat(spec == null ? null : spec.getFormat());
   }

   // mark the class so it could be removed to avoid accumulation of calc rows
   private static class TimeSeriesRow0 extends TimeSeriesRow {
      public TimeSeriesRow0(String tcol, int dtype, Object missingval, ChartInfo cinfo) {
         super(tcol, dtype, missingval);
         this.cinfo = cinfo;
      }

      @Override
      protected boolean isFillTimeGap(String dim) {
         if(!cinfo.isMultiStyles()) {
            return true;
         }

         VSDataRef ref = cinfo.getRTFieldByFullName(dim);

         if(ref instanceof ChartAggregateRef) {
            int type = ((ChartAggregateRef) ref).getRTChartType();
            return GraphTypes.supportsFillTimeGap(type);
         }

         return true;
      }

      // running total needs to carry over previous value. (52186, 52332)
      @Override
      protected boolean isRunningTotal(String dim) {
         VSDataRef ref = cinfo.getRTFieldByFullName(ElementVO.getBaseName(dim));

         if(ref instanceof ChartAggregateRef) {
            Calculator calc = ((ChartAggregateRef) ref).getCalculator();

            if(calc != null) {
               if(calc.getType() == Calculator.RUNNINGTOTAL) {
                  return true;
               }
            }
         }

         return false;
      }

      private final ChartInfo cinfo;
   }

   private static class MidValue extends Scale.Value {
      @Override
      public double getValue(Scale scale) {
         double min = scale.getMin();
         double max = scale.getMax();
         return min + (max - min) / 2;
      }
   }

   private static class MinValue extends Scale.Value {
      @Override
      public double getValue(Scale scale) {
         double min = scale.getMin();
         double max = scale.getMax();
         return min - (max - min);
      }
   }

   private static class MaxValue extends Scale.Value {
      @Override
      public double getValue(Scale scale) {
         double min = scale.getMin();
         double max = scale.getMax();
         return max + (max - min);
      }
   }

   private static class AxisHLColorFrame extends HLColorFrame {
      private final HighlightGroup group;
      private final ChartRef chartRef;

      public AxisHLColorFrame(HighlightGroup group, ChartRef chartRef) {
         super(null, group, null);
         this.group = group;
         this.chartRef = chartRef;
      }

      @Override
      public Color getColor(DataSet data, String col, int row) {
         return getColor(data.getData(col, row));
      }

      @Override
      public Color getColor(Object val) {
         TextHighlight highlight = (TextHighlight) group.findGroup(val);

         if(highlight != null) {
            return highlight.getForeground();
         }

         return null;
      }

      @Override
      public boolean isHighlighted(String hlname, DataSet data) {
         for(int r = 0; r < data.getRowCount(); r++) {
            Object val = data.getData(chartRef.getFullName(), r);

            if(group.findGroup(val) != null) {
               return true;
            }
         }

         return false;
      }

      @Override
      public Highlight[] getHighlights() {
         return Arrays.stream(group.getNames())
            .map(n -> group.getHighlight(n)).toArray(Highlight[]::new);
      }
   }

   private static class AxisFontFrame extends FontFrame {
      private final HighlightGroup group;

      public AxisFontFrame(HighlightGroup group) {
         this.group = group;
      }

      @Override
      public Font getFont(Object val) {
         TextHighlight highlight = (TextHighlight) group.findGroup(val);

         if(highlight != null) {
            return highlight.getFont();
         }

         return null;
      }
   }

   // RED for sparkline
   private static final Color SOFT_RED = new Color(212, 71, 71);
   // estimates for an X axis's length before layout: the gap between the Y labels and the
   // plot, the band a Y axis title takes, and the share of the width a side legend takes
   // (a typical legend, under the 30% cap of a modern side legend)
   private static final double EST_Y_LABEL_GAP = 8;
   private static final double EST_Y_TITLE_BAND = 16;
   private static final double EST_SIDE_LEGEND_SHARE = 0.25;

   protected ArrayList<String> xdims; // x dimensions
   protected ArrayList<String> xmeasures; // x measures
   protected ArrayList<String> ydims; // y dimensions
   protected ArrayList<String> ymeasures; // y measures
   protected Map<String, String> xdimlabels; // x dimension labels
   protected Map<String, String> ydimlabels; // y dimension labels
   protected Map<String, String> xmeasurelabels; // x measure labels
   protected Map<String, String> ymeasurelabels; // y measure labels
   protected Map<String, Scale> scales; // col -> scale
   protected boolean fake; // fake chart indicator
   private boolean topDownApplied; // category axis reversed to list the first at the top
   protected ChartInfo info; // chart info stores data info
   protected final ChartDescriptor desc; // chart descriptor stores view info
   protected final ChartDescriptor desc0; // original (non-runtime) chart descriptor

   /**
    * The context this graph resolves modern chrome against, fixed at construction because the
    * methods that need it see only descriptors and scales. The viewsheet constructor knows the
    * assembly; the report constructor knows there is none.
    */
   protected final VizContext vizContext;
   private final VSCompositeFormat chartFormat; // the assembly's card format, null without one
   protected final Insets chartPadding; // the assembly's padding, null without an assembly
   private final Set<AxisSpec> seededOffLines = Collections.newSetFromMap(new IdentityHashMap<>());
   protected EGraph graph; // element graph
   protected DataSet adata; // all data if brushing exists, null otherwise
   protected DataSet odata; // normal data
   protected DataSet data; // data include brushing and all
   protected ConditionList bconds; // brush condition list
   protected Comparator voComparator; // comparator to force brush point on top
   protected Set<Coordinate> rotatedCoords;
   protected VariableTable vars; // variable table
   protected String cubeType;

   private final ChartInfo origInfo; // the original chart info
   protected Dimension graphSize = null;
   private ConditionList zconds; // zoom condition list

   private ColorFrame acolor; // color frame for all data if brushing exists
   private final VSFrameVisitor cvisitor; // color visitor
   private final VSFrameVisitor tvisitor; // texture visitor
   private final VSFrameVisitor shpvisitor; // shape visitor
   private final VSFrameVisitor lnvisitor; // line visitor
   private final VSFrameVisitor szvisitor; // shape visitor
   private final VSFrameVisitor txtvisitor; // shape visitor
   private final VSColorFrameStrategy cstrategy;
   private final VSTextureFrameStrategy tstrategy;
   private final VSShapeFrameStrategy shpstrategy;
   private final VSLineFrameStrategy lnstrategy;
   private final VSSizeFrameStrategy szstrategy;
   private final VSTextFrameStrategy txtstrategy;
   private Object querySandbox;
   private DateComparisonInfo dateComparison;
   protected Color brushHLColor = BrushingColor.getHighlightColor();
   protected Color brushDimColor = BrushingColor.getDimColor();
   protected boolean companionBrushing;
   private boolean directionColors; // up and down colours replace the single colour
   protected boolean maxMode = false;
   private transient Viewsheet vs;

   private static final Logger LOG = LoggerFactory.getLogger(GraphGenerator.class);
}
