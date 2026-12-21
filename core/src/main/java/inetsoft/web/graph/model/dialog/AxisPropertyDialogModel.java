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
package inetsoft.web.graph.model.dialog;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import inetsoft.graph.data.PairsDataSet;
import inetsoft.report.composition.graph.GraphTypeUtil;
import inetsoft.report.composition.graph.GraphUtil;
import inetsoft.report.composition.region.ChartArea;
import inetsoft.uql.CompositeValue;
import inetsoft.uql.viewsheet.XDimensionRef;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.VSChartChromeDefaults;
import inetsoft.uql.viewsheet.internal.VizContext;
import inetsoft.util.Tool;

import java.awt.*;
import java.io.Serializable;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.*;

@JsonIgnoreProperties(ignoreUnknown = true)
public class AxisPropertyDialogModel implements Serializable {
   public AxisPropertyDialogModel() {
   }

   static int shownLabelGap(AxisDescriptor axisDesc, VizContext ctx) {
      int gap = VSChartChromeDefaults.resolveAxisLabelGap(
         axisDesc.getLabelGap(), axisDesc.hasLabelGapValue(), ctx);
      // DefaultAxis draws a zero gap as 2
      return gap == 0 ? 2 : gap;
   }

   static Boolean labelGapFollowsDefault(AxisDescriptor axisDesc, VizContext ctx) {
      return ctx.modern ? !axisDesc.hasLabelGapUserValue() : null;
   }

   public AxisPropertyDialogModel(ChartInfo cInfo, AxisDescriptor axisDesc,
      boolean isFacetGrid, ChartArea area, String columnName, boolean outer,
      boolean linear, String axisType, boolean maxMode, VizContext ctx)
   {
      this.linear = linear;
      this.outer = outer;
      this.aliasSupported = !(GraphTypes.isMekko(cInfo.getChartType()) &&
         "top_x_axis".equals(axisType));
      ChartRef ref = cInfo.getFieldByName(columnName, true);

      this.timeSeries = ref instanceof XDimensionRef && !outer &&
         ((XDimensionRef) ref).isTimeSeries() && GraphUtil.isTimeSeriesVisible(cInfo, ref);
      // the time axis of a Gantt is built from its Start/End/Milestone measures: a time scale
      // that takes a minimum, a maximum and an increment, but is neither linear nor a
      // time-series dimension. its bounds are dates, so it never gets the numeric (linear)
      // scale options
      this.ganttTime = !outer && GraphTypes.isGantt(cInfo.getChartType()) &&
         ref instanceof ChartAggregateRef;

      if(ganttTime) {
         linear = false;
         this.linear = false;
      }

      // create AxisLinePaneModel.
      axisLinePaneModel = new AxisLinePaneModel();
      axisLinePaneModel.setAxisType(axisType);

      boolean isShowAxisLine =
         maxMode ? axisDesc.isMaxModeLineVisible(ctx) : axisDesc.isLineVisible();
      boolean isShowAxisLineEnabled =
         GraphUtil.isShowAxisLineEnabled(cInfo, isFacetGrid, columnName, outer, axisType, area);
      axisLinePaneModel.setShowAxisLine(isShowAxisLine);
      axisLinePaneModel.setShowAxisLineEnabled(isShowAxisLineEnabled);
      axisLinePaneModel.setShowTicks(axisDesc.isTicksVisible());
      boolean lineColorEnabled = isLineColorEnabled(cInfo, columnName, axisType, outer,
                                                    isShowAxisLineEnabled, isFacetGrid);
      axisLinePaneModel.setLineColorEnabled(lineColorEnabled);

      if(ganttTime) {
         // the dialog works in calendar dates in the server time zone
         axisLinePaneModel.setMinimum(formatDate(axisDesc.getMinimum()));
         axisLinePaneModel.setMaximum(formatDate(axisDesc.getMaximum()));
      }
      else {
         axisLinePaneModel.setMinimum(axisDesc.getMinimum() == null ?
            "" : axisDesc.getMinimum() + "");
         axisLinePaneModel.setMaximum(axisDesc.getMaximum() == null ?
            "" : axisDesc.getMaximum() + "");
      }

      axisLinePaneModel.setMinorIncrement(axisDesc.getMinorIncrement() == null ?
         "" : axisDesc.getMinorIncrement() + "");
      axisLinePaneModel.setIncrement(
         axisDesc.getIncrement() ==  null ? "" : axisDesc.getIncrement() + "");
      axisLinePaneModel.setFakeScale(GraphTypes.isMekko(cInfo.getChartType()) &&
                                        "left_y_axis".equals(axisType));

      if(axisDesc.getLineColor() != null) {
         axisLinePaneModel.setLineColor(
            "#" + Tool.colorToHTMLString(
               VSChartChromeDefaults.resolveAxisLineColor(axisDesc.getLineColor(), ctx)));
      }

      if(!linear) {
         axisLinePaneModel.setIgnoreNull(axisDesc.isNoNull());
         axisLinePaneModel.setTruncate(axisDesc.isTruncate());
      }
      else {
         axisLinePaneModel.setLogarithmicScale(axisDesc.isLogarithmicScale());
         axisLinePaneModel.setShared(axisDesc.isSharedRange());
         axisLinePaneModel.setReverse(axisDesc.isReversed());
      }

      boolean appliedDC = cInfo instanceof VSChartInfo && ((VSChartInfo) cInfo).isAppliedDateComparison();
      boolean showAxisLabelEnabled = isShowAxisLabelEnabled(cInfo, columnName, axisType, appliedDC);

      boolean hasDualAxis = false;

      for(ChartRef yRef : cInfo.getYFields()) {
         if(yRef instanceof ChartAggregateRef && ((ChartAggregateRef) yRef).isSecondaryY()) {
            hasDualAxis = true;
            break;
         }
      }

      // create AxisLabelPaneModel.
      axisLabelPaneModel = new AxisLabelPaneModel();
      axisLabelPaneModel.setShowAxisLabel(
         maxMode ? axisDesc.isMaxModeLabelVisible() : axisDesc.isLabelVisible());
      axisLabelPaneModel.setShowAxisLabelEnabled(showAxisLabelEnabled);
      // For Pareto charts the "Labels on Opposite Side" option is not supported on measure axes
      // (the right y-axis is always the cumulative-percentage axis). Reset to false so that any
      // chart previously saved with this flag set will have the primary axis restored on open/OK.
      // (Bug #74142). Dimension axes on y are not affected by the cumulative-percentage conflict,
      // so allow "Labels on Opposite Side" for them. (Bug #74191)
      // For the inner axes of a scatter matrix the option breaks shared-axis alignment across
      // cells; reset to false to heal any chart previously saved with this flag set. (Bug #74136)
      axisLabelPaneModel.setLabelOnSecondaryAxis(axisDesc.isLabelOnSecondaryAxis() &&
         !(GraphTypes.isPareto(cInfo.getRTChartType()) && linear) &&
         (outer || !GraphTypeUtil.isScatterMatrix(cInfo)));

      // A right_y_axis click can mean either a true secondary y-axis OR a primary axis whose
      // labels were moved to the right via "Labels on Opposite Side".
      // Only hide the option for a true secondary axis, or for the primary axis in a dual axis chart.
      // Similarly for top_x_axis: it can be a true secondary X axis (X measure with
      // isSecondaryY=true in a transposed chart) OR labels moved via "Labels on Opposite Side".
      // The secondary X axis position is hardcoded in RectCoord and cannot be moved by
      // labelOnSecondaryAxis, so hide the option for both the secondary X axis and its primary.
      boolean isSecondaryYAxis = "right_y_axis".equals(axisType) && !axisDesc.isLabelOnSecondaryAxis();
      // Bug #74177: only restrict the option for measure (linear) y-axis; dimension axes on y
      // do not conflict with dual-axis setup and should support "Labels on Opposite Side".
      boolean isPrimaryInDualAxis = "left_y_axis".equals(axisType) && hasDualAxis && linear;
      boolean hasSecondaryXAxis = Arrays.stream(cInfo.getRTXFields())
         .anyMatch(f -> f instanceof ChartAggregateRef && ((ChartAggregateRef) f).isSecondaryY());
      axisLabelPaneModel.setSecondary(
         isSecondaryYAxis || isPrimaryInDualAxis ||
         // Secondary X axis (a top_x_axis whose column ref has isSecondaryY=true). (Bug #74047)
         ("top_x_axis".equals(axisType) && ref instanceof ChartAggregateRef &&
            ((ChartAggregateRef) ref).isSecondaryY()) ||
         // Primary X axis when a secondary X axis exists. (Bug #74047)
         ("bottom_x_axis".equals(axisType) && hasSecondaryXAxis) ||
         GraphTypes.isRadar(cInfo.getRTChartType()) ||
         GraphTypes.isMekko(cInfo.getRTChartType()) ||
         GraphTypes.is3DBar(cInfo.getRTChartType()) ||
         // Only restrict for Pareto measure axes; dimension axes on y support the option. (Bug #74191)
         (GraphTypes.isPareto(cInfo.getRTChartType()) && linear) ||
         // Inner axes of a scatter matrix share scale across cells; moving labels to the
         // opposite side breaks cell alignment. (Bug #74136)
         (!outer && GraphTypeUtil.isScatterMatrix(cInfo)));

      axisLabelPaneModel.setLabelGap(shownLabelGap(axisDesc, ctx));
      axisLabelPaneModel.setLabelGapFollowsDefault(labelGapFollowsDefault(axisDesc, ctx));

      RotationRadioGroupModel rotationRadioGroupModel = new RotationRadioGroupModel();
      CompositeTextFormat textFormat;

      if(columnName != null) {
         textFormat = axisDesc.getColumnLabelTextFormat(columnName);

         if(textFormat == null) {
            textFormat = (CompositeTextFormat) axisDesc.getAxisLabelTextFormat().clone();
            axisDesc.setColumnLabelTextFormat(columnName, textFormat);
         }
      }
      else {
         textFormat = axisDesc.getAxisLabelTextFormat();
      }

      Number rotation = textFormat.getRotation();
      rotationRadioGroupModel.setRotation(rotation == null ? "auto" : rotation + "");
      axisLabelPaneModel.setRotationRadioGroupModel(rotationRadioGroupModel);

      // create AliasPaneModel.
      aliasPaneModel = new AliasPaneModel();
      String[][] axisItems = GraphUtil.getAxisItems(columnName, area);
      List<ModelAlias> aliasList = new ArrayList<>();
      Set added = new HashSet();

      for(String[] pair : axisItems) {
         if(pair == null || added.contains(pair[0])) {
            continue;
         }

         String item = pair[0];
         String alias = axisDesc.getLabelAlias(item == null ? "" : item);
         String text = pair[1];

         if(alias == null || "".equals(alias) || "null".equals(alias) && text != null) {
            alias = text == null ? "" : text;
         }

         added.add(item);
         aliasList.add(new ModelAlias(text, item, alias));
      }

      aliasPaneModel.setAliasList(aliasList.toArray(new ModelAlias[aliasList.size()]));
   }

   public static boolean isShowAxisLabelEnabled(ChartInfo cInfo, String columnName,
                                                String axisType, boolean appliedDC)
   {
      boolean showAxisLabelEnabled = true;
      ChartRef chartRef = cInfo.getFieldByName(columnName, appliedDC);

      if(chartRef == null && !("_Parallel_Label_".equals(columnName) ||
         PairsDataSet.XMEASURE_NAME.equals(columnName) || PairsDataSet.YMEASURE_NAME.equals(columnName) ||
         (GraphTypes.isMekko(cInfo.getChartType()) && "left_y_axis".equals(axisType))))
      {
         showAxisLabelEnabled = false;
      }
      return showAxisLabelEnabled;
   }

   public static boolean isLineColorEnabled(ChartInfo cInfo, String columnName, String axisType,
                                            boolean outer, boolean axisLineEnabled, boolean facetGrid)
   {
      boolean innerXFacet = false;

      for(int i = cInfo.getXFieldCount() - 1; i >= 0; i--) {
         if(GraphUtil.isDimension(cInfo.getXField(i))) {
            innerXFacet = cInfo.getXField(i).getFullName().equals(columnName);
            break;
         }
      }

      // y2 could be on top in rotated chart.
      boolean measure = !GraphUtil.isDimension(cInfo.getFieldByName(columnName, true));
      // top axis line color determined by the bottom (primary) x axis, so it's color
      // should not be enabled. (54651)
      boolean topFacetX = "top_x_axis".equals(axisType) || "x".equals(axisType) && outer;
      boolean lineColorEnabled = (!topFacetX && axisLineEnabled || facetGrid || measure) ||
          !GraphTypes.isRect(cInfo.getRTChartType()) && innerXFacet ||
          GraphTypes.isMekko(cInfo.getRTChartType()) ||
          GraphTypes.isFunnel(cInfo.getRTChartType());
      return lineColorEnabled;
   }

   public void updateAxisPropertyDialogModel(AxisDescriptor axisDesc, String columnName,
                                             String axisType, boolean maxMode, VizContext ctx)
   {
      CompositeTextFormat cfmt = null;

      if(columnName != null && !"parallel".equals(axisType)) {
         cfmt = axisDesc.getColumnLabelTextFormat(columnName);

         if(cfmt == null) {
            cfmt = (CompositeTextFormat) axisDesc.getAxisLabelTextFormat().clone();
            axisDesc.setColumnLabelTextFormat(columnName, cfmt);
         }
      }
      else {
         cfmt = axisDesc.getAxisLabelTextFormat();
      }

      // Parsed before the first write: a bad number must not leave the descriptor half-applied.
      Float incrementValue = null;
      Float maximumValue = null;
      Float minimumValue = null;
      Float minorIncrementValue = null;
      Long ganttMaximumValue = null;
      Long ganttMinimumValue = null;

      if(this.linear || this.timeSeries && !this.outer || this.ganttTime) {
         String increment = axisLinePaneModel.getIncrement();
         incrementValue = increment == null || "".equals(increment) ? null
            : Float.valueOf(increment);
      }

      if(this.linear) {
         String maximum = axisLinePaneModel.getMaximum();
         String minimum = axisLinePaneModel.getMinimum();
         String minorIncrement = axisLinePaneModel.getMinorIncrement();
         maximumValue = maximum == null || "".equals(maximum) ? null : Float.valueOf(maximum);
         minimumValue = minimum == null || "".equals(minimum) ? null : Float.valueOf(minimum);
         minorIncrementValue = minorIncrement == null || "".equals(minorIncrement)
            ? null : Float.valueOf(minorIncrement);
      }

      if(this.ganttTime) {
         ganttMaximumValue = parseTime(axisLinePaneModel.getMaximum(), true);
         ganttMinimumValue = parseTime(axisLinePaneModel.getMinimum(), false);
      }

      boolean line = axisLinePaneModel.isShowAxisLine();

      if(maxMode && !ctx.modern) {
         axisDesc.setMaxModeLineVisible(line);
      }
      else if(maxMode) {
         // max mode follows the normal line under modern
         if(line != axisDesc.isMaxModeLineVisible(ctx)) {
            axisDesc.setMaxModeLineVisible(line);

            if(line && !axisDesc.isLineVisible()) {
               axisDesc.setAuthorLineVisible(true);
            }
         }
      }
      else if(line != axisDesc.isLineVisible()) {
         axisDesc.setAuthorLineVisible(line);
      }

      Color color = Tool.getColorFromHexString(axisLinePaneModel.getLineColor());

      // WYSIWYG: the panel shows the modern-resolved line color; skip persisting an unchanged
      // (modern-display) value so gate-off stays byte-identical and no descriptor is dirtied
      if(!Tool.equals(color, VSChartChromeDefaults.resolveAxisLineColor(axisDesc.getLineColor(), ctx))) {
         axisDesc.setLineColor(color);
      }
      axisDesc.setTicksVisible(axisLinePaneModel.isShowTicks());

      if(this.linear || this.timeSeries && !this.outer || this.ganttTime) {
         axisDesc.setIncrement(incrementValue);
      }

      // a Gantt time axis keeps its bounds as epoch milliseconds; a float would lose hours
      if(this.ganttTime) {
         axisDesc.setMaximum(ganttMaximumValue);
         axisDesc.setMinimum(ganttMinimumValue);
      }

      if(this.linear) {
         axisDesc.setMaximum(maximumValue);
         axisDesc.setMinimum(minimumValue);
         axisDesc.setMinorIncrement(minorIncrementValue);
         axisDesc.setLogarithmicScale(axisLinePaneModel.isLogarithmicScale());
         axisDesc.setReversed(axisLinePaneModel.isReverse());

         // only a change is the author's, so an Apply leaves a seeded range to the seed
         if(axisLinePaneModel.isShared() != axisDesc.isSharedRange()) {
            axisDesc.setAuthorSharedRange(axisLinePaneModel.isShared());
         }
      }
      else {
         axisDesc.setNoNull(axisLinePaneModel.isIgnoreNull());
         axisDesc.setTruncate(axisLinePaneModel.isTruncate());
      }

      if(maxMode) {
         axisDesc.setMaxModeLabelVisible(axisLabelPaneModel.isShowAxisLabel());
      }
      else {
         axisDesc.setLabelVisible(axisLabelPaneModel.isShowAxisLabel());
      }

      axisDesc.setLabelOnSecondaryAxis(axisLabelPaneModel.isLabelOnSecondaryAxis());

      Boolean labelGapFollowsDefault = axisLabelPaneModel.getLabelGapFollowsDefault();

      if(labelGapFollowsDefault == null) {
         // no checkbox was shown, so store only a real edit
         if(axisLabelPaneModel.getLabelGap() != shownLabelGap(axisDesc, ctx)) {
            axisDesc.setLabelGap(axisLabelPaneModel.getLabelGap());
         }
      }
      else if(labelGapFollowsDefault) {
         // clearing the author tier hands the gap back to the stylesheet or the density default
         axisDesc.resetLabelGap(CompositeValue.Type.USER);
      }
      else {
         axisDesc.setLabelGap(axisLabelPaneModel.getLabelGap());
      }

      RotationRadioGroupModel rotationRadioGroupModel =
         axisLabelPaneModel.getRotationRadioGroupModel();
      String rotation = rotationRadioGroupModel.getRotation();
      CompositeTextFormat labelFormat = axisDesc.getColumnLabelTextFormat(columnName);

      if("auto".equals(rotation)) {
         if(null != cfmt.getUserDefinedFormat().getRotation()){
            cfmt.getUserDefinedFormat().setRotation(null);
            axisDesc.getAxisLabelTextFormat().getUserDefinedFormat().setRotation(null);

            if(labelFormat != null) {
               labelFormat.getUserDefinedFormat().setRotation(null);
            }
         }
      }
      else if(!Tool.equals(cfmt.getRotation(), Float.parseFloat(rotation))) {
         cfmt.getUserDefinedFormat().setRotation(Float.parseFloat(rotation));
         axisDesc.getAxisLabelTextFormat().getUserDefinedFormat()
            .setRotation(Float.parseFloat(rotation));

         if(labelFormat != null) {
            labelFormat.getUserDefinedFormat().setRotation(Float.parseFloat(rotation));
         }
      }

      ModelAlias[] aliasList = aliasPaneModel.getAliasList();

      for(int i = 0; i < aliasList.length; i++) {
         ModelAlias item = aliasList[i];
         String alias = item.getAlias().trim();
         String label = item.getLabel();
         String value = item.getValue();

         alias = (alias == null || alias.length() == 0 || Tool.equals(label, alias)) ? null : alias;
         axisDesc.setLabelAlias(value, alias);
      }
   }

   public AxisLinePaneModel getAxisLinePaneModel() {
      return axisLinePaneModel;
   }

   public void setAxisLinePaneModel(AxisLinePaneModel axisLinePaneModel) {
      this.axisLinePaneModel = axisLinePaneModel;
   }

   public AxisLabelPaneModel getAxisLabelPaneModel() {
      return axisLabelPaneModel;
   }

   public void setAxisLabelPaneModel(AxisLabelPaneModel axisLabelPaneModel) {
      this.axisLabelPaneModel = axisLabelPaneModel;
   }

   public AliasPaneModel getAliasPaneModel() {
      return aliasPaneModel;
   }

   public void setAliasPaneModel(AliasPaneModel aliasPaneModel) {
      this.aliasPaneModel = aliasPaneModel;
   }


   public boolean getLinear() {
      return this.linear;
   }

   public void setLinear(boolean linear) {
      this.linear = linear;
   }

   public boolean getTimeSeries() {
      return this.timeSeries;
   }

   public void setTimeSeries(boolean timeSeries) {
      this.timeSeries = timeSeries;
   }

   /**
    * Parse a Gantt time bound, null when blank. A yyyy-MM-dd date is read in the server time
    * zone: the start of that day for a minimum, and the last millisecond of that day for a
    * maximum, so a milestone or bar on the maximum date is fully inside the axis. A number is
    * a bound already in epoch milliseconds and is kept as is.
    */
   static Long parseTime(String time, boolean end) {
      if(time == null || "".equals(time.trim())) {
         return null;
      }

      String str = time.trim();

      if(str.matches("\\d{4}-\\d{2}-\\d{2}")) {
         LocalDate date = LocalDate.parse(str);
         ZoneId zone = ZoneId.systemDefault();
         return end ? date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1 :
            date.atStartOfDay(zone).toInstant().toEpochMilli();
      }

      return Math.round(Double.parseDouble(str));
   }

   /**
    * The yyyy-MM-dd date, in the server time zone, of a bound in epoch milliseconds, "" when
    * unset.
    */
   static String formatDate(Number time) {
      return time == null ? "" :
         Instant.ofEpochMilli(time.longValue()).atZone(ZoneId.systemDefault())
            .toLocalDate().toString();
   }

   public boolean getGanttTime() {
      return this.ganttTime;
   }

   public void setGanttTime(boolean ganttTime) {
      this.ganttTime = ganttTime;
   }

   public boolean getOuter() {
      return this.outer;
   }

   public void setOuter(boolean outer) {
      this.outer = outer;
   }

   public boolean isAliasSupported() {
      return aliasSupported;
   }

   public void setAliasSupported(boolean aliasSupported) {
      this.aliasSupported = aliasSupported;
   }

   public int getIndexByName(String[] arr, String name) {
      int index = 0;

      for(int i = 0; i < arr.length; i++) {
         if(name.equals(arr[i])) {
            index = i;
         }
      }

      return index;
   }

   private AxisLinePaneModel axisLinePaneModel;
   private AxisLabelPaneModel axisLabelPaneModel;
   private AliasPaneModel aliasPaneModel;
   private boolean timeSeries;
   private boolean ganttTime;
   private boolean linear;
   private boolean outer;
   private boolean aliasSupported;
}
