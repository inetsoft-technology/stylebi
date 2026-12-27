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
package inetsoft.web.viewsheet.model.chart;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import inetsoft.report.Hyperlink;
import inetsoft.report.TableDataPath;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.composition.graph.GraphTypeUtil;
import inetsoft.report.composition.graph.GraphUtil;
import inetsoft.uql.asset.Assembly;
import inetsoft.uql.asset.ConfirmException;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VSUtil;
import inetsoft.uql.viewsheet.internal.VizContext;
import inetsoft.uql.viewsheet.internal.richtitle.ResolvedRichTitle;
import inetsoft.report.internal.Util;
import inetsoft.util.MessageException;
import inetsoft.web.adhoc.model.FormatInfoModel;
import inetsoft.web.composer.model.vs.HyperlinkModel;
import inetsoft.web.graph.GraphBuilder;
import inetsoft.web.graph.model.*;
import inetsoft.web.viewsheet.model.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.awt.*;
import java.awt.geom.RectangularShape;
import java.util.*;
import java.util.List;
import java.util.stream.Collectors;

@JsonIgnoreProperties(ignoreUnknown = true)
public class VSChartModel extends VSObjectModel<ChartVSAssembly> implements ChartModel {
   public VSChartModel(ChartVSAssembly assembly, RuntimeViewsheet rvs) {
      super(assembly, rvs);

      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) assembly.getInfo();
      TableDataPath titlePath = new TableDataPath(-1, TableDataPath.TITLE);
      VSCompositeFormat compositeFormat = info.getFormatInfo().getFormat(titlePath, false);

      // the band at the width the chart is drawn at
      int titleHeight = info.getTitleHeight((int) getObjectFormat().getWidth());

      this.titleFormat = new VSFormatModel(compositeFormat, info);
      this.titleFormat.setPositions(new Point(0, 0),
         new Dimension((int) this.getObjectFormat().getWidth(), titleHeight));

      this.titleVisible = info.isTitleVisible();
      this.title = info.getTitle();
      // laid out at the lane of the size the chart is drawn at
      this.richTitle = info.isTitleVisible() && info.isRichTitleActive() ?
         info.resolveRichTitle(info.getRichTitleLaneWidth((int) getObjectFormat().getWidth())) :
         null;
      this.richTitleSpoken = richTitle != null ? info.getSpokenTitle() : null;
      resolveFooter(info, false);

      this.showValues = info.getChartDescriptor().getPlotDescriptor().isValuesVisible();
      this.empty = info.getTableName() == null;
      //Edited only through wizard
      this.editedByWizard = info.isEditedByWizard();
      // defensive copy: Insets is mutable, and the assembly's stored instance must not be aliased
      Insets infoPadding = info.getLayoutPadding();
      this.padding = infoPadding == null ? null : (Insets) infoPadding.clone();
      this.topLabelOverhang = infoPadding == null ? 0 : info.getTopLabelOverhang();
      setHasDynamic(containsDynamic(assembly));
      this.isWordCloud = GraphTypeUtil.isWordCloud(assembly.getVSChartInfo());
      this.scatterMatrix = GraphTypeUtil.isScatterMatrix(assembly.getVSChartInfo());
      this.noData = info.isNoData();
      this.summarySortCol = info.getSummarySortCol();
      this.summarySortVal = info.getSummarySortVal();
      this.titleLinkValue = info.getTitleLinkValue();
      this.emptyPlotLinkValue = info.getEmptyPlotLinkValue();

      Optional<ViewsheetSandbox> box = Optional.ofNullable(rvs)
         .flatMap(RuntimeViewsheet::getViewsheetSandbox);

      if(titleLinkValue != null) {
         Hyperlink.Ref ref = new Hyperlink.Ref(this.titleLinkValue);
         box.ifPresent(b -> applyLinkParameters(ref, b));
         this.titleLinkModel = HyperlinkModel.createHyperlinkModel(ref);
      }

      if(emptyPlotLinkValue != null) {
         Hyperlink.Ref ref = new Hyperlink.Ref(this.emptyPlotLinkValue);
         box.ifPresent(b -> applyLinkParameters(ref, b));
         this.emptyPlotLinkModel = HyperlinkModel.createHyperlinkModel(ref);
      }
   }

   // the footer at the size the chart is drawn at, as the plot's height takes it off
   private void resolveFooter(ChartVSAssemblyInfo info, boolean enlarged) {
      int width = (int) getObjectFormat().getWidth();
      int height = (int) getObjectFormat().getHeight();
      footer = info.resolveFooter(width, height, enlarged, VizContext.of(info).dark);
      footerSpoken = footer == null ? null : info.getSpokenFooter();
      footerBand = footer == null ? null : info.getFooterBand(width, height, enlarged);
   }

   private boolean containsDynamic(ChartVSAssembly assembly) {
      return assembly.getVSChartInfo().getDynamicValues().stream()
         .anyMatch(VSUtil::isDynamic);
   }

   @Override
   public int getChartType() {
      return chartType;
   }

   @Override
   public void setChartType(int type) {
      this.chartType = type;
   }

   @Override
   public List<Axis> getAxes() {
      return axes;
   }

   @Override
   public void setAxes(List<Axis> axes) {
      this.axes = axes;
   }

   @Override
   public List<Facet> getFacets() {
      return facets;
   }

   @Override
   public void setFacets(List<Facet> facets) {
      this.facets = facets;
   }

   @Override
   public List<LegendContainer> getLegends() {
      return legends;
   }

   @Override
   public void setLegends(List<LegendContainer> legends) {
      this.legends = legends;
   }

   @Override
   public Plot getPlot() {
      return plot;
   }

   @Override
   public void setPlot(Plot plot) {
      this.plot = plot;
   }

   @Override
   public List<Title> getTitles() {
      return titles;
   }

   @Override
   public void setTitles(List<Title> titles) {
      this.titles = titles;
   }

   @Override
   public ArrayList<String> getStringDictionary() {
      return stringDictionary;
   }

   @Override
   public void setStringDictionary(ArrayList<String> stringDictionary) {
      this.stringDictionary = stringDictionary;
   }

   @Override
   public boolean isAxisHidden() {
      return axisHidden;
   }

   @Override
   public void setAxisHidden(boolean axisHidden) {
      this.axisHidden = axisHidden;
   }

   @Override
   public boolean isTitleHidden() {
      return titleHidden;
   }

   @Override
   public void setTitleHidden(boolean titleHidden) {
      this.titleHidden = titleHidden;
   }

   @Override
   public boolean isLegendHidden() {
      return legendHidden;
   }

   @Override
   public void setLegendHidden(boolean legendHidden) {
      this.legendHidden = legendHidden;
   }

   @Override
   public int getLegendOption() {
      return legendOption;
   }

   @Override
   public void setLegendOption(int legendOption) {
      this.legendOption = legendOption;
   }

   @Override
   public boolean isMaxMode() {
      return maxMode;
   }

   @Override
   public void setMaxMode(boolean maxMode) {
      this.maxMode = maxMode;
   }

   @Override
   public boolean isShowValues() {
      return showValues;
   }

   @Override
   public void setShowValues(boolean showValues) {
      this.showValues = showValues;
   }

   @Override
   public String getTooltipStyle() {
      return tooltipStyle;
   }

   @Override
   public void setTooltipStyle(String tooltipStyle) {
      this.tooltipStyle = tooltipStyle;
   }

   @Override
   public boolean isSnapTooltip() {
      return snapTooltip;
   }

   @Override
   public void setSnapTooltip(boolean snapTooltip) {
      this.snapTooltip = snapTooltip;
   }

   @Override
   public boolean isInlineSvg() {
      return inlineSvg;
   }

   @Override
   public void setInlineSvg(boolean inlineSvg) {
      this.inlineSvg = inlineSvg;
   }

   @Override
   public RectangularShape getLegendsBounds() {
      return this.legendsBounds;
   }

   @Override
   public void setLegendsBounds(RectangularShape bounds) {
      this.legendsBounds = bounds;
   }

   @Override
   public RectangularShape getContentBounds() {
      return contentBounds;
   }

   @Override
   public void setContentBounds(RectangularShape contentBounds) {
      this.contentBounds = contentBounds;
   }

   /**
    * Check if the y and y2 titles are a row above the plot (not detected from the bounds, as
    * the row may sit entirely in the band above the content).
    */
   @Override
   public boolean isTitleLane() {
      return titleLane;
   }

   @Override
   public void setTitleLane(boolean titleLane) {
      this.titleLane = titleLane;
   }

   /**
    * Get the part of the title row inside the content bounds, 0 when there is no row.
    */
   @Override
   public double getTitleLaneHeight() {
      return titleLaneHeight;
   }

   /**
    * Gets the width the chart is authored at (the device layout size when set, otherwise the
    * assembly's pixel size). Unlike the object format size, it is not replaced by the enlarged
    * size, so the client can keep the authored shape when the chart is enlarged.
    */
   public int getOriginalWidth() {
      return originalWidth;
   }

   public void setOriginalWidth(int originalWidth) {
      this.originalWidth = originalWidth;
   }

   /**
    * Gets the height the chart is authored at.
    *
    * @see #getOriginalWidth()
    */
   public int getOriginalHeight() {
      return originalHeight;
   }

   public void setOriginalHeight(int originalHeight) {
      this.originalHeight = originalHeight;
   }

   /**
    * Gets the authored size of a chart: the device layout size when set, otherwise the pixel
    * size of the assembly (the pair VSEventUtil uses for the same purpose).
    */
   static Dimension getOriginalSize(ChartVSAssemblyInfo info, Viewsheet viewsheet) {
      final Dimension size = info.getLayoutSize(false);
      return size != null ? size : viewsheet.getPixelSize(info);
   }

   @Override
   public void setTitleLaneHeight(double titleLaneHeight) {
      this.titleLaneHeight = titleLaneHeight;
   }

   /**
    * Check if the hyperlink indicator is on ("hyperlink.indicator" is "true"). In the modern look
    * the indicator is a hover cue and a touch dot on linked axis labels, and with it off none of
    * the cue, the dot and the pointer cursor of a linked label or element shows.
    */
   public boolean isHyperlinkIndicator() {
      return hyperlinkIndicator;
   }

   public void setHyperlinkIndicator(boolean hyperlinkIndicator) {
      this.hyperlinkIndicator = hyperlinkIndicator;
   }

   public boolean isBrushed() {
      return brushed;
   }

   public void setBrushed(boolean brushed) {
      this.brushed = brushed;
   }

   public boolean isZoomed() {
      return zoomed;
   }

   public void setZoomed(boolean zoomed) {
      this.zoomed = zoomed;
   }

   public boolean isHasFlyovers() {
      return hasFlyovers;
   }

   public boolean isFlyOnClick() {
      return flyOnClick;
   }

   public boolean isDataTipOnClick() {
      return dataTipOnClick;
   }

   public void setDataTipOnClick(boolean dataTipOnClick) {
      this.dataTipOnClick = dataTipOnClick;
   }

   public void setHasFlyovers(boolean hasFlyovers) {
      this.hasFlyovers = hasFlyovers;
   }

   public boolean isPlotHighlightEnabled() {
      return plotHighlightEnabled;
   }

   public void setPlotHighlightEnabled(boolean plotHighlightEnabled) {
      this.plotHighlightEnabled = plotHighlightEnabled;
   }

   public boolean isPlotFilterEnabled() {
      return plotFilterEnabled;
   }

   public void setPlotFilterEnabled(boolean plotFilterEnabled) {
      this.plotFilterEnabled = plotFilterEnabled;
   }

   @Override
   public boolean isMapInfo() {
      return mapInfo;
   }

   @Override
   public void setMapInfo(boolean mapInfo) {
      this.mapInfo = mapInfo;
   }

   /**
    * Check if multistyle.
    */
   public boolean isMultiStyles() {
      return multiStyles;
   }

   /**
    * Set if multistyle.
    */
   public void setMultiStyles(boolean multi) {
      this.multiStyles = multi;
   }

   public boolean isEnableAdhoc() { return enableAdhoc; }

   public boolean isShowResizePreview() {
      return showResizePreview;
   }

   public VSFormatModel getTitleFormat() {
      return titleFormat;
   }

   public boolean isTitleVisible() {
      return titleVisible;
   }

   public String getTitle() {
      return title;
   }

   public void setTitleFormat(VSFormatModel titleFormat) {
      this.titleFormat = titleFormat;
   }

   public void setTitleVisible(boolean titleVisible) {
      this.titleVisible = titleVisible;
   }

   public void setTitle(String title) {
      this.title = title;
   }

   @JsonInclude(JsonInclude.Include.NON_NULL)
   @JsonProperty(access = JsonProperty.Access.READ_ONLY)
   public ResolvedRichTitle getRichTitle() {
      return richTitle;
   }

   public void setRichTitle(ResolvedRichTitle richTitle) {
      this.richTitle = richTitle;
   }

   /**
    * @return the sentence a screen reader says for the rich title, or null without one.
    */
   @JsonInclude(JsonInclude.Include.NON_NULL)
   public String getRichTitleSpoken() {
      return richTitleSpoken;
   }

   @JsonInclude(JsonInclude.Include.NON_NULL)
   @JsonProperty(access = JsonProperty.Access.READ_ONLY)
   public ResolvedRichTitle getFooter() {
      return footer;
   }

   /**
    * @return the sentence a screen reader says for the footer, or null when none is drawn.
    */
   @JsonInclude(JsonInclude.Include.NON_NULL)
   public String getFooterSpoken() {
      return footerSpoken;
   }

   /**
    * @return the height the footer takes off the plot, or null when none is drawn.
    */
   @JsonInclude(JsonInclude.Include.NON_NULL)
   public Integer getFooterBand() {
      return footerBand;
   }

   public void setInvalid(boolean invalid) {
      this.invalid = invalid;
   }

   public boolean isInvalid() {
      return this.invalid;
   }

   public boolean isEmpty() {
      return empty;
   }

   public void setEmpty(boolean empty) {
      this.empty = empty;
   }

   @Override
   public boolean isChangedByScript() {
      return changedByScript;
   }

   @Override
   public void setChangedByScript(boolean changedByScript) {
      this.changedByScript = changedByScript;
   }

   @Override
   public boolean isHasLegend() {
      return hasLegend;
   }

   @Override
   public void setHasLegend(boolean hasLegend) {
      this.hasLegend = hasLegend;
   }

   public boolean isEditedByWizard() {
      return editedByWizard;
   }

   public void setEditedByWizard(boolean editedByWizard) {
      this.editedByWizard = editedByWizard;
   }

   public Insets getPadding() {
      return padding;
   }

   /**
    * The part of padding.top that is label room, not the card inset. The corner kebab leaves it
    * out so it sits at the same height as the strip of a chart with its title shown.
    */
   public int getTopLabelOverhang() {
      return topLabelOverhang;
   }

   public List<String> getAxisFields() {
      return axisFields;
   }

   public void setAxisFields(List<String> axisFields) {
      this.axisFields = axisFields;
   }

   @Override
   public ArrayList<RegionMeta> getRegionMetaDictionary() {
      return regionMetaDictionary;
   }

   /**
    * Check if the areas of this chart may be loaded together with those of other charts.
    */
   public boolean isParallelLoad() {
      return parallelLoad;
   }

   public boolean isWordCloud() {
      return isWordCloud;
   }

   @Override
   public boolean isScatterMatrix() {
      return scatterMatrix;
   }

   @Override
   public void setScatterMatrix(boolean scatterMatrix) {
      this.scatterMatrix = scatterMatrix;
   }

   @Override
   public boolean isWebMap() {
      return webMap;
   }

   @Override
   public void setWebMap(boolean webMap) {
      this.webMap = webMap;
   }

   @Override
   public boolean isNavEnabled() {
      return navEnabled;
   }

   @Override
   public void setNavEnabled(boolean navEnabled) {
      this.navEnabled = navEnabled;
   }

   public boolean isDateComparisonEnabled() {
      return dateComparisonEnabled;
   }

   public void setDateComparisonEnabled(boolean dateComparisonEnabled) {
      this.dateComparisonEnabled = dateComparisonEnabled;
   }

   public boolean isDateComparisonDefined() {
      return dateComparisonDefined;
   }

   public void setDateComparisonDefined(boolean dateComparisonDefined) {
      this.dateComparisonDefined = dateComparisonDefined;
   }

   public boolean isCustomPeriod() {
      return customPeriod;
   }

   public void setCustomPeriod(boolean customPeriod) {
      this.customPeriod = customPeriod;
   }

   public String getDateComparisonDescription() {
      return dateComparisonDescription;
   }

   public void setDateComparisonDescription(String dateComparisonDescription) {
      this.dateComparisonDescription = dateComparisonDescription;
   }

   @Override
   public boolean isNoData() {
      return noData;
   }

   @Override
   public void setNoData(boolean noData) {
      this.noData = noData;
   }

   public int getSummarySortCol() {
      return summarySortCol;
   }

   public void setSummarySortCol(int sortCol) {
      this.summarySortCol = sortCol;
   }

   public int getSummarySortVal() {
      return summarySortVal;
   }

   public void setSummarySortVal(int sortVal) {
      this.summarySortVal = sortVal;
   }

   public boolean isAppliedDateComparison() {
      return appliedDateComparison;
   }

   public void setAppliedDateComparison(boolean appliedDateComparison) {
      this.appliedDateComparison = appliedDateComparison;
   }

   public FormatInfoModel getErrorFormat() {
      return errorFormat;
   }

   public void setErrorFormat(FormatInfoModel errorFormat) {
      this.errorFormat = errorFormat;
   }

   @JsonIgnore
   public Hyperlink getTitleLinkValue() {
      return titleLinkValue;
   }

   public void setTitleLinkValue(Hyperlink titleLinkValue) {
      this.titleLinkValue = titleLinkValue;
   }

   public HyperlinkModel getTitleLinkModel() {
      return titleLinkModel;
   }

   public void setTitleLinkModel(HyperlinkModel titleLinkModel) {
      this.titleLinkModel = titleLinkModel;
   }

   @JsonIgnore
   public Hyperlink getEmptyPlotLinkValue() {
      return emptyPlotLinkValue;
   }

   public void setEmptyPlotLinkValue(Hyperlink emptyPlotLinkValue) {
      this.emptyPlotLinkValue = emptyPlotLinkValue;
   }

   public HyperlinkModel getEmptyPlotLinkModel() {
      return emptyPlotLinkModel;
   }

   public void setEmptyPlotLinkModel(HyperlinkModel emptyPlotLinkModel) {
      this.emptyPlotLinkModel = emptyPlotLinkModel;
   }

   private void applyLinkParameters(Hyperlink.Ref ref, ViewsheetSandbox box) {
      if(box == null) {
         return;
      }

      if(ref.isSendReportParameters()) {
         Util.addLinkParameter(ref, box.getAllVariables());
      }

      if(ref.isSendSelectionParameters()) {
         VSUtil.addSelectionParameter(ref, box.getSelections());
      }
   }

   private int chartType = GraphTypes.CHART_AUTO;
   private List<Axis> axes = new ArrayList<>();
   private List<Facet> facets = new ArrayList<>();
   private List<LegendContainer> legends = new ArrayList<>();
   private Plot plot;
   private List<Title> titles = new ArrayList<>();
   private ArrayList<String> stringDictionary = new ArrayList<>();
   private ArrayList<RegionMeta> regionMetaDictionary = new ArrayList<>();
   private boolean multiStyles = false;
   private boolean axisHidden = false;
   private boolean titleHidden = false;
   private boolean legendHidden = false;
   private int legendOption = LegendsDescriptor.NO_LEGEND;
   private boolean maxMode = false;
   private boolean showValues = false;
   private String tooltipStyle;
   private boolean snapTooltip = false;
   private boolean inlineSvg = false;
   private boolean brushed = false;
   private boolean zoomed = false;
   private boolean hasFlyovers = false;
   private boolean flyOnClick = false;
   private boolean dataTipOnClick = false;
   private boolean plotHighlightEnabled = false;
   private boolean plotFilterEnabled = false;
   private boolean mapInfo = false;
   private boolean enableAdhoc = false;
   private RectangularShape legendsBounds;
   private RectangularShape contentBounds;
   private boolean titleLane;
   private double titleLaneHeight;
   private int originalWidth;
   private int originalHeight;
   private boolean hyperlinkIndicator = true;
   private boolean showResizePreview;
   private VSFormatModel titleFormat;
   private boolean titleVisible;
   private boolean invalid;
   private String title;
   private ResolvedRichTitle richTitle;
   private String richTitleSpoken;
   private ResolvedRichTitle footer;
   private String footerSpoken;
   private Integer footerBand;
   private boolean empty;
   private boolean changedByScript;
   private boolean editedByWizard = true; //Not edited by binding
   private Insets padding;
   private int topLabelOverhang;
   private boolean hasLegend;
   private List<String> axisFields = new ArrayList<>();
   private static final Logger LOG = LoggerFactory.getLogger(VSChartModel.class);
   private boolean isWordCloud;
   private boolean scatterMatrix;
   private boolean webMap;
   private boolean navEnabled = true;
   private boolean dateComparisonEnabled;
   private boolean dateComparisonDefined;
   private boolean appliedDateComparison;
   private boolean customPeriod;
   private String dateComparisonDescription;
   private boolean noData;
   private int summarySortCol;
   private int summarySortVal;
   private FormatInfoModel errorFormat;
   private Hyperlink titleLinkValue;
   private HyperlinkModel titleLinkModel;
   private Hyperlink emptyPlotLinkValue;
   private HyperlinkModel emptyPlotLinkModel;

   private boolean parallelLoad;

   @Component
   public static final class VSChartModelFactory
      extends VSObjectModelFactory<ChartVSAssembly, VSChartModel>
   {
      public VSChartModelFactory() {
         super(ChartVSAssembly.class);
      }

      /**
       * Check if the graph of the chart can be built at the same time as, and before or after, the
       * graphs of the other charts (Bug #85335). The charts that color or shape by the same column
       * share one frame, and the chart built first decides what the values look like, so they are
       * built one at a time in the order their areas are requested. A script can change the
       * binding or anything else, date comparison adds its own color binding, and the column of
       * a variable or expression color or shape is not reliably known from the binding, so a
       * chart with any of them is never built together with others.
       */
      static boolean isParallelLoad(ChartVSAssembly assembly) {
         final ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) assembly.getInfo();
         final Viewsheet viewsheet = assembly.getViewsheet();
         final String script = info.getScript();

         if(viewsheet == null || info.isScriptEnabled() && script != null && !script.isBlank() ||
            assembly.getVSChartInfo().isAppliedDateComparison() ||
            getSharedFrameRefs(assembly).stream().anyMatch(VSChartModelFactory::isDynamicBinding))
         {
            return false;
         }

         final Set<String> columns = getSharedFrameColumns(assembly);

         for(Assembly other : viewsheet.getAssemblies()) {
            if(other != assembly && other instanceof ChartVSAssembly chart &&
               !Collections.disjoint(columns, getSharedFrameColumns(chart)))
            {
               return false;
            }
         }

         return true;
      }

      /**
       * Get the color, shape and node color bindings of the chart, the only ones whose frames
       * are shared between charts.
       */
      private static List<AestheticRef> getSharedFrameRefs(ChartVSAssembly assembly) {
         final VSChartInfo cinfo = assembly.getVSChartInfo();
         final List<AestheticRef> refs = new ArrayList<>();

         for(boolean runtime : new boolean[] { false, true }) {
            final List<? extends ChartBindable> bindables = cinfo.isMultiAesthetic() ?
               cinfo.getAestheticAggregateRefs(runtime) : List.of(cinfo);

            for(ChartBindable bindable : bindables) {
               refs.add(bindable.getColorField());
               refs.add(bindable.getShapeField());
            }
         }

         if(cinfo instanceof RelationChartInfo relation) {
            refs.add(relation.getNodeColorField());
         }

         refs.removeIf(Objects::isNull);
         return refs;
      }

      /**
       * Check if the column of the binding is given by a variable or an expression.
       */
      private static boolean isDynamicBinding(AestheticRef ref) {
         final DataRef field = ref.getDataRef();

         return field instanceof VSDimensionRef dimension &&
            VSUtil.isDynamicValue(dimension.getGroupColumnValue()) ||
            field instanceof VSAggregateRef aggregate &&
            VSUtil.isDynamicValue(aggregate.getColumnValue());
      }

      /**
       * Get the columns the chart may share a color or shape frame on.
       */
      private static Set<String> getSharedFrameColumns(ChartVSAssembly assembly) {
         final Set<String> columns = new HashSet<>();

         for(AestheticRef ref : getSharedFrameRefs(assembly)) {
            // a continuous measure has a linear frame, which is not shared
            if(ref.getDataRef() instanceof ChartAggregateRef aggregate &&
               !aggregate.isDiscrete())
            {
               continue;
            }

            // the frame is shared by the name, or by the attribute for a logical model, so
            // e.g. the discrete sum and average of one attribute share it too
            final DataRef field =
               ref.getRTDataRef() != null ? ref.getRTDataRef() : ref.getDataRef();
            final String attribute = field == null ? null : field.getAttribute();

            for(String name : new String[] { ref.getFullName(), attribute }) {
               if(name != null && !name.isEmpty()) {
                  if(name.startsWith(ChartAggregateRef.DISCRETE_PREFIX)) {
                     name = name.substring(ChartAggregateRef.DISCRETE_PREFIX.length());
                  }

                  // a model attribute is shared without its entity
                  columns.add(name.substring(name.indexOf(':') + 1));
               }
            }
         }

         return columns;
      }

      @Override
      public VSChartModel createModel(ChartVSAssembly assembly, RuntimeViewsheet rvs) {
         final VSChartInfo cinfo = assembly.getVSChartInfo();
         final ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) assembly.getInfo();
         final Dimension maxSize = info.getMaxSize();

         final Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();

         if(box.isEmpty()) {
            return null;
         }

         final Viewsheet viewsheet =
            assembly.isEmbedded() ? info.getViewsheet() : box.get().getViewsheet();

         if(viewsheet == null) {
            return null;
         }

         cinfo.setLocalMap(VSUtil.getLocalMap(viewsheet, assembly.getName()));
         final VSChartModel model = new VSChartModel(assembly, rvs);
         model.setInvalid(true);

         try {
            model.parallelLoad = isParallelLoad(assembly);
         }
         catch(Exception ex) {
            // it reads the binding of every chart, so a problem in another chart must not fail
            // the model of this one. the chart is loaded alone.
            LOG.warn("Failed to check if {} can be loaded in parallel", assembly.getName(), ex);
         }

         // the authored size, read before the enlarged size below replaces the object size
         final Dimension originalSize = getOriginalSize(info, viewsheet);
         model.originalWidth = originalSize.width;
         model.originalHeight = originalSize.height;

         if(maxSize != null) {
            final VSFormatModel objectFormat = model.getObjectFormat();
            objectFormat.setPositions(new Point(0, 0), maxSize);
            objectFormat.setzIndex(info.getMaxModeZIndex());
            model.maxMode = true;
            model.resolveFooter(info, true);

            // the enlarged chart draws a wider lane, its rows clear of the way back
            if(model.richTitle != null) {
               model.richTitle = info.resolveMaxModeRichTitle();
               model.richTitleSpoken = info.getSpokenTitle();
               model.titleFormat.setPositions(
                  new Point(0, 0),
                  new Dimension((int) model.titleFormat.getWidth(),
                                info.getMaxModeTitleHeight()));
            }
         }

         try {
            final int chartType = cinfo.getRTChartType();
            model.showResizePreview = GraphTypes.supportResizePreview(chartType);
            model.enableAdhoc = cinfo.isAdhocEnabled();
            model.brushed = assembly.containsBrushSelection();

            VSSelection zoomSelection = info.getZoomSelection();
            VSSelection excludeSelection = info.getExcludeSelection();
            model.zoomed = zoomSelection != null && zoomSelection.getPointCount() > 0 ||
               excludeSelection != null && excludeSelection.getPointCount() > 0;
            String[] flyovers =
               VSUtil.getValidFlyovers(info.getFlyoverViews(), assembly.getViewsheet());
            model.hasFlyovers = flyovers != null && flyovers.length > 0;
            model.flyOnClick = info.isFlyOnClick();
            model.dataTipOnClick = info.isTipOnClick();
            model.plotHighlightEnabled = !GraphTypes.isRadarN(cinfo);
            model.mapInfo = cinfo instanceof VSMapInfo;
            model.setInvalid(!GraphUtil.isValidChart(cinfo));
         }
         catch(MessageException | ConfirmException e) {
            throw e;
         }
         catch(Exception ex) {
            // @ankitmathur, For Feature #1597, If the chart cannot be properly
            // rendered due to a user binding error, prevent the chart from getting
            // completely removed from the Viewsheet and send back the model in it's
            // current state.
            LOG.error("Failed to properly render chart", ex);
            return model;
         }

         ChartDescriptor desc = info.getChartDescriptor();
         VSChartModel chartModel =
            (VSChartModel) new GraphBuilder(assembly, cinfo, null, desc, model).build();
         model.setAxisFields(Arrays.stream(cinfo.getBindingRefs(false))
                                .map(a -> a.getFullName()).collect(Collectors.toList()));

         return chartModel;
      }
   }
}
