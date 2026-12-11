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

import inetsoft.graph.aesthetic.GShape;
import inetsoft.graph.aesthetic.ShapeFrame;
import inetsoft.graph.aesthetic.SizeFrame;
import inetsoft.graph.aesthetic.StaticShapeFrame;
import inetsoft.graph.aesthetic.StaticSizeFrame;
import inetsoft.graph.coord.Coordinate;
import inetsoft.graph.coord.RectCoord;
import inetsoft.graph.data.DataSet;
import inetsoft.graph.data.DataSetComparator;
import inetsoft.graph.element.GraphtDataSelector;
import inetsoft.graph.element.PointElement;
import inetsoft.graph.guide.axis.CompactDates;
import inetsoft.graph.guide.form.TargetParameter;
import inetsoft.graph.internal.GDefaults;
import inetsoft.graph.internal.GTool;
import inetsoft.graph.scale.CategoricalScale;
import inetsoft.graph.scale.Scale;
import inetsoft.graph.scale.TimeScale;
import inetsoft.uql.VariableTable;
import inetsoft.uql.XConstants;
import inetsoft.uql.XCube;
import inetsoft.uql.asset.DateRangeRef;
import inetsoft.uql.asset.SourceInfo;
import inetsoft.uql.asset.internal.AssetUtil;
import inetsoft.uql.util.XUtil;
import inetsoft.uql.viewsheet.XAggregateRef;
import inetsoft.uql.viewsheet.XDimensionRef;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VSDensityDefaults;
import inetsoft.util.*;

import java.awt.*;
import java.io.Serializable;
import java.text.Format;
import java.util.List;
import java.util.*;
import java.util.stream.IntStream;

/**
 * GanttGraphGenerator generates gantt element graph.
 *
 * @version 13.4
 * @author InetSoft Technology Corp
 */
public class GanttGraphGenerator extends MergedGraphGenerator {
   /**
    * Constructor.
    * @param chart the specified chart.
    * @param adata the data generated without brushing, null if no brushing.
    * @param data the data generated with brushing.
    * @param vars the specified variable table.
    */
   public GanttGraphGenerator(ChartVSAssemblyInfo chart, DataSet adata, DataSet data,
                              VariableTable vars, DataSet vdata, int sourceType, Dimension size)
   {
      super(chart, adata, data, vars, vdata, sourceType, size);
      this.chart = chart;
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
   public GanttGraphGenerator(ChartInfo info, ChartDescriptor desc, DataSet adata, DataSet data,
                              VariableTable vars, String vsrc, int sourceType, Dimension size)
   {
      super(info, desc, adata, data, vars, vsrc, sourceType, size);
   }

   /**
    * Create element graph internally.
    */
   @Override
   protected void createEGraph0() {
      // 1. add fields
      addXDFields(); // add x dimension fields
      addYDFields(); // add y dimension fields
      List<String> hidden = collapseYDims();
      addGanttFields();
      checkValidity();
      addSummaryRows(hidden);

      // 2. add elements
      createElement(GraphTypes.CHART_GANTT, ganttFields.toArray(new String[0]), null);

      // 3. add coords
      Scale xscale = ydims.size() > 0 ? scales.get(ydims.get(ydims.size() - 1)) : null;
      String[] ganttFields = getGanttFields();
      Scale yscale = ganttFields.length > 0 ? scales.get(ganttFields[0]) : null;
      RectCoord coord = new RectCoord(xscale, yscale);
      coord.transpose();

      fixCoordProperties(coord, GraphTypes.CHART_GANTT);
      fixGanttCoord(coord);

      Coordinate graphCoord = createCoord(coord, GraphTypes.CHART_GANTT);

      // classic keeps the dimension's own by-value order (largest value, ties by name)
      if(vizContext.modern) {
         applyStartOrder(graphCoord);
      }

      graph.setCoordinate(graphCoord);
   }

   /**
    * Cut the Y dimensions to the viewer's collapsed level, when the chart draws it as summary
    * bars. Everything after this reads the cut list.
    * @return the hidden Y dimensions, empty when the chart is drawn fully expanded.
    */
   private List<String> collapseYDims() {
      GanttChartInfo ginfo = (GanttChartInfo) info;

      ganttLevel = -1;

      // checked before the cube is looked up
      if(chart == null || !vizContext.modern || !(info instanceof VSChartInfo vinfo) ||
         ginfo.getRTStartField() == null || ginfo.getRTEndField() == null ||
         !GanttSummaryLevels.isEligible(vinfo, getCube(), vizContext.modern, isBrusingTarget()))
      {
         return List.of();
      }

      // the chart's axis has the level controls, collapsed or not
      ganttLevel = chart.getGanttDeepestLevel();

      if(!chart.isGanttCollapsed()) {
         return List.of();
      }

      List<String> visible = GanttSummaryLevels.visibleYDims(ydims, chart.getGanttDeepestLevel());
      // a task is keyed by every level, the hidden ones included
      allYDims = new ArrayList<>(ydims);
      List<String> hidden = new ArrayList<>(ydims.subList(visible.size(), ydims.size()));
      ydims.subList(visible.size(), ydims.size()).clear();
      return hidden;
   }

   /**
    * The cube of the chart's source, as the chart's axis drill finds it, null if none.
    */
   private XCube getCube() {
      XCube cube = chart.getXCube();
      SourceInfo src = chart.getSourceInfo();

      if(cube == null && src != null) {
         cube = AssetUtil.getCube(src.getPrefix(), src.getSource());
      }

      return cube;
   }

   /**
    * Append a summary row for each group of the visible dimensions to the data, for the
    * summary bar element; the task rows stay for the milestones.
    * @param hidden the hidden Y dimensions, outermost first; none for a fully expanded chart.
    */
   private void addSummaryRows(List<String> hidden) {
      if(hidden.isEmpty()) {
         return;
      }

      List<String> groups = new ArrayList<>(xdims);
      groups.addAll(ydims);
      // [start, end, milestone, progress, baselineStart, baselineEnd]
      String[] f = ganttFields.toArray(new String[0]);
      // a task's milestone rows count once: keyed as the bar element keys a bar segment (the
      // dimensions of every level, Start, End and both baseline dates when both are bound)
      List<String> segment = new ArrayList<>(xdims);
      segment.addAll(allYDims);
      segment.add(f[0]);
      segment.add(f[1]);

      if(f[4] != null && f[5] != null) {
         segment.add(f[4]);
         segment.add(f[5]);
      }

      List<GanttSummaryRollup.Summary> summaries =
         new GanttSummaryRollup(data, f[0], f[1], f[2], f[3], f[4], f[5]).rollup(groups, segment);

      data = new GanttSummaryDataSet(data, summaries, groups, f[0], f[1], f[3], f[4], f[5]);
      summary = true;
   }

   @Override
   int getGanttLevel() {
      return ganttLevel;
   }

   @Override
   protected boolean isGanttSummary() {
      return summary;
   }

   @Override
   protected List<String> getGanttTaskDims() {
      return summary ? allYDims : super.getGanttTaskDims();
   }

   /**
    * Order the task rows of each Y dimension sorted by value on the Start field by their
    * earliest Start, so a project plan reads in sequence. The dimension's own by-value order
    * takes the largest Start of a task (a task with several segments or milestone rows sorts
    * by its last one) and breaks ties by name. An inner dimension is ordered within its parent
    * (each cell's scale is initialized with the parent's rows), a parent by its own earliest
    * Start; a dimension with no sort (None/Original) keeps the data order.
    */
   private void applyStartOrder(Coordinate coord) {
      ChartRef start = ((GanttChartInfo) info).getRTStartField();

      if(start == null || coord == null) {
         return;
      }

      String startCol = GraphUtil.getName(start);
      // the fallback for a task with no Start, only when both baseline slots are bound
      ChartRef baselineStart = ((GanttChartInfo) info).getRTBaselineStartField();
      String baselineCol = baselineStart != null &&
         ((GanttChartInfo) info).getRTBaselineEndField() != null ?
         GraphUtil.getName(baselineStart) : null;

      for(ChartRef ref : info.getRTYFields()) {
         // a level hidden by a collapse has no rows on the axis
         if(!(ref instanceof XDimensionRef dim) || !ydims.contains(GraphUtil.getName(ref))) {
            continue;
         }

         int order = dim.getOrder();

         if(order != XConstants.SORT_VALUE_ASC && order != XConstants.SORT_VALUE_DESC ||
            !isStartField(dim.getSortByCol(), start))
         {
            continue;
         }

         String field = GraphUtil.getName(ref);

         for(Scale scale : coord.getScales()) {
            String[] fields = scale.getFields();

            if(scale instanceof CategoricalScale && fields.length > 0 &&
               field.equals(fields[fields.length - 1]))
            {
               ((CategoricalScale) scale).setComparator(
                  new StartOrder(field, startCol, baselineCol,
                                 order == XConstants.SORT_VALUE_ASC));
            }
         }
      }
   }

   /**
    * Check if a dimension's sort-by-value column is the Gantt's Start field.
    */
   private static boolean isStartField(String sortBy, ChartRef start) {
      if(sortBy == null) {
         return false;
      }

      return sortBy.equals(GraphUtil.getName(start)) || sortBy.equals(start.getName()) ||
         start instanceof XAggregateRef && sortBy.equals(((XAggregateRef) start).getFullName(false));
   }

   /**
    * Orders the values of a task column by the earliest Start of their rows, ties (and
    * values with no Start, placed last) in the order the values first appear in the data. A
    * task with no Start on any row (only a baseline) is ordered by its earliest Baseline Start
    * instead, when there is a baseline column.
    */
   static class StartOrder implements DataSetComparator {
      StartOrder(String col, String startCol, String baselineCol, boolean asc) {
         this.col = col;
         this.startCol = startCol;
         this.baselineCol = baselineCol;
         this.asc = asc;
      }

      private StartOrder(StartOrder proto, DataSet data) {
         this(proto.col, proto.startCol, proto.baselineCol, proto.asc);
         this.data = data;
         // the 'all' column when brushed, so the rows don't move on brushing
         String vcol = data.indexOfHeader(BrushDataSet.ALL_HEADER_PREFIX + startCol) >= 0
            ? BrushDataSet.ALL_HEADER_PREFIX + startCol : startCol;
         boolean hasStart = data.indexOfHeader(vcol) >= 0;
         String bcol = baselineCol == null ? null :
            data.indexOfHeader(BrushDataSet.ALL_HEADER_PREFIX + baselineCol) >= 0 ?
            BrushDataSet.ALL_HEADER_PREFIX + baselineCol : baselineCol;
         boolean hasBaseline = bcol != null && data.indexOfHeader(bcol) >= 0;
         Map<Object, Object> baselines = new HashMap<>();

         for(int i = 0; i < data.getRowCount(); i++) {
            Object key = key(data.getData(col, i));
            Object start = hasStart ? data.getData(vcol, i) : null;
            Object baseline = hasBaseline ? data.getData(bcol, i) : null;
            Entry entry = entries.get(key);

            if(entry == null) {
               entries.put(key, new Entry(entries.size(), start));
            }
            else if(start != null && (entry.start == null || Tool.compare(start, entry.start) < 0)) {
               entry.start = start;
            }

            Object earliest = baselines.get(key);

            if(baseline != null && (earliest == null || Tool.compare(baseline, earliest) < 0)) {
               baselines.put(key, baseline);
            }
         }

         // a task with no Start on any row takes its earliest Baseline Start
         for(Map.Entry<Object, Entry> e : entries.entrySet()) {
            if(e.getValue().start == null) {
               e.getValue().start = baselines.get(e.getKey());
            }
         }
      }

      @Override
      public DataSetComparator getComparator(DataSet data) {
         return data == null || data == this.data ? this : new StartOrder(this, data);
      }

      @Override
      public Comparator getComparator(int row) {
         return this;
      }

      @Override
      public int compare(DataSet data, int row1, int row2) {
         return compare(data.getData(col, row1), data.getData(col, row2));
      }

      @Override
      public int compare(Object v1, Object v2) {
         Object k1 = key(v1);
         Object k2 = key(v2);
         Entry e1 = entries.get(k1);
         Entry e2 = entries.get(k2);

         // values not in the data (not expected) after the others, by value
         if(e1 == null || e2 == null) {
            return e1 != null ? -1 : e2 != null ? 1 : Tool.compare(k1, k2);
         }

         if(e1.start != null && e2.start != null) {
            int result = Tool.compare(e1.start, e2.start);

            if(result != 0) {
               return asc ? result : -result;
            }
         }
         // a task with no Start goes last
         else if(e1.start != null || e2.start != null) {
            return e1.start != null ? -1 : 1;
         }

         return Integer.compare(e1.first, e2.first);
      }

      @Override
      public String getValueCol() {
         return startCol;
      }

      // the value as the categorical scale holds it
      private static Object key(Object val) {
         return val instanceof CategoricalScale.ScaleValue
            ? ((CategoricalScale.ScaleValue) val).getScaleValue() : GDefaults.getValue(val);
      }

      private static final class Entry implements Serializable {
         Entry(int first, Object start) {
            this.first = first;
            this.start = start;
         }

         final int first;
         Object start;
      }

      private final String col;
      private final String startCol;
      private final String baselineCol;
      private final boolean asc;
      private final Map<Object, Entry> entries = new HashMap<>();
      private transient DataSet data;
   }

   /**
    * Add all the y measures.
    */
   private void addGanttFields() {
      GanttChartInfo ginfo = (GanttChartInfo) info;
      // [start, end, milestone, progress, baselineStart, baselineEnd, taskId, predecessor,
      // linkType, lag], a null kept for an unbound field so the indices stay fixed. progress is
      // per-bar data only, never on the time scale; the baseline dates are on it (modern only),
      // so the axis covers them. the dependency fields (6 to 9) are dimensions read per row
      ChartRef[] chartRefs = { ginfo.getRTStartField(), ginfo.getRTEndField(),
                             ginfo.getRTMilestoneField(), ginfo.getRTProgressField(),
                             ginfo.getRTBaselineStartField(), ginfo.getRTBaselineEndField(),
                             ginfo.getRTTaskIdField(), ginfo.getRTPredecessorField(),
                             ginfo.getRTLinkTypeField(), ginfo.getRTLagField() };

      for(ChartRef ref : chartRefs) {
         if(ref == null) {
            ganttFields.add(null);
            continue;
         }

         String name = GraphUtil.getName(ref);
         int index2 = data.indexOfHeader(name);

         if(index2 < 0) {
            throw new MessageException(
               Catalog.getCatalog().getString("common.viewsheet.aggrInvalid", name));
         }

         ganttFields.add(name);
      }

      String[] ganttFields = getGanttFields();

      if(ganttFields.length > 0) {
         TimeScale scale = new TimeScale(ganttFields);
         scale.setScaleOption(scale.getScaleOption() | Scale.NO_NULL);
         scale.getAxisSpec().setAbbreviate(true);
         // classic keeps the half-unit gap at both ends of the time axis
         scale.setFill(vizContext.modern);
         scales.put(ganttFields[0], scale);
         fixMScale(ganttFields[0], info.getChartType());
      }
   }

   /**
    * Set coordinate properties.
    */
   private void fixGanttCoord(RectCoord coord) {
      // fixCoordProperties() replaces the AxisSpec on both the time scale (Y) and
      // the categorical scale (X), so any custom AxisSpec settings must be re-applied
      // here, after fixCoordProperties() has run.
      Scale yScale = coord.getYScale();

      if(yScale != null) {
         boolean fit = false;

         // a target date outside the tasks is kept in the plot by squeezing the plot, which
         // leaves the time axis short of the target, so the axis must cover it
         if(yScale instanceof TimeScale) {
            ((TimeScale) yScale).setExtraValues(getTargetDates());
         }

         if(vizContext.modern && yScale instanceof TimeScale) {
            TimeScale time = (TimeScale) yScale;
            // the chart's own padding, as the title gap uses
            Insets padding = chartPadding != null ? chartPadding
               : VSDensityDefaults.chartPadding(vizContext);
            // a script-built graph has no size; nominal width as the label rules use
            double width = graphSize != null ? graphSize.width : 1000;
            double tasks = coord.getXScale() == null ? 0 :
               ModernLabelRule.columnLimitPx(
                  coord.getXScale().getAxisSpec().getTextSpec().getFont(), width);
            double plot = width - padding.left - padding.right - tasks;
            // a milestone on an end of the time axis gets its marker's own half-size of room,
            // so it is not cut off and its date stays exact. bars need none, and an interior
            // milestone changes nothing. the end keeps its pad for the last tick label and
            // takes the larger of the two needs, not their sum
            boolean[] edges = getMilestoneEdges(time);
            double half = edges[0] || edges[1] ? getMilestoneHalfPx() : 0;
            double startPx = edges[0] ? half : 0;
            double endPx = edges[1] ? Math.max(padding.right, half) : padding.right;
            // each end's fraction is taken of the plot left after the other end's room, so the
            // two rooms come out at their pixel sizes together (with no start room the end pad
            // is what it was)
            time.setStartPadRatio(startPx > 0 ? edgeRoomRatio(startPx, plot - endPx) : 0);
            time.setEndPadRatio(endPadRatio(endPx, plot - startPx));

            AxisDescriptor axis = getAxisDescriptor(time, "y");

            // the room above comes from an estimate of the plot width; a legend, an axis title
            // or other chrome can make the real plot narrower and the room short. the edge
            // diamonds then also take part in the coordinate's keep-in-plot rescale, which
            // works on the real plot and adds only what is missing (nothing when the room is
            // enough). not with an author bound: data cut off by it must not squeeze the plot
            if((edges[0] || edges[1]) && axis.getMinimum() == null &&
               axis.getMaximum() == null)
            {
               setMarkersInPlot();
            }

            CompositeTextFormat format = getAxisLabelFormat(axis, time.getFields(), false);

            // an author increment or date format keeps the classic ticks
            if(time.getIncrement() == null && !CompactDateRule.hasAuthorFormat(format)) {
               Font font = time.getAxisSpec().getTextSpec().getFont();
               // widest label plus the flat gap
               double label = widestMonthLabel(font, CompactDateRule.locale()) + 4;
               time.setLabelFit(plot, label);
               fit = plot > 0 && label > 0;
            }
         }

         // labels between ticks unless the fit puts them on ticks
         // classic keeps the labels on the ticks
         yScale.getAxisSpec().setLabelBetween(vizContext.modern && !fit);
      }

      Scale xScale = coord.getXScale();
      if(xScale != null) {
         // draw grid lines between task rows rather than through the labels.
         xScale.getAxisSpec().setGridBetween(vizContext.modern);
      }
   }

   /**
    * Get the dates, in milliseconds, of the constant lines of the time axis targets, as
    * addTarget() will draw them (a fixed date, TODAY, or a variable or script that resolves to
    * a date). Formula targets (average, percentile, bands) depend on the data and are left out.
    * Empty when the targets are not kept in the plot (the same condition as TargetForm's
    * inPlot), as then the plot is not squeezed to hold them.
    */
   private long[] getTargetDates() {
      PlotDescriptor plotdesc = desc.getPlotDescriptor();

      if(plotdesc == null || !plotdesc.isInPlot() || isZooming()) {
         return new long[0];
      }

      List<Long> dates = new ArrayList<>();

      for(int i = 0; i < desc.getTargetCount(); i++) {
         GraphTarget target = desc.getTarget(i);

         if(!GraphTarget.GANTT_TIME_AXIS.equals(target.getField()) ||
            !(target.getStrategy() instanceof DynamicLineWrapper line))
         {
            continue;
         }

         for(TargetParameterWrapper param : line.getParameters()) {
            if(!param.isDateField() || param.isTimeField()) {
               continue;
            }

            for(TargetParameter value : param.unwrap()) {
               // 0 is what a date that can not be parsed turns into
               if(value.getFormula() == null && value.getConstantValue() != 0) {
                  dates.add((long) value.getConstantValue());
               }
            }
         }
      }

      return dates.stream().mapToLong(Long::longValue).toArray();
   }

   /**
    * The range fraction that makes a pad of padPx pixels on an axis of plotPx pixels.
    */
   static double endPadRatio(double padPx, double plotPx) {
      return plotPx > 2 * padPx ? padPx / (plotPx - padPx) : 0;
   }

   /**
    * The range fraction that makes markerHalfPx pixels of room at an end of an axis of plotPx
    * pixels, so a marker centred on the end date is drawn whole.
    */
   static double edgeRoomRatio(double markerHalfPx, double plotPx) {
      return plotPx > 2 * markerHalfPx ? markerHalfPx / (plotPx - markerHalfPx) : 0;
   }

   /**
    * Check whether a milestone sits on the first and/or last date of the time scale, as the
    * scale will find them in the data (the brushed and the all columns included).
    *
    * @return {at the start, at the end}.
    */
   private boolean[] getMilestoneEdges(TimeScale time) {
      boolean[] edges = { false, false };
      String milestone = ganttFields.size() > 2 ? ganttFields.get(2) : null;

      if(milestone == null || data == null) {
         return edges;
      }

      // the columns the scale reads, as TimeScale.init() picks them
      String[] flds = time.getDataFields();

      if(flds == null || flds.length == 0) {
         flds = time.getFields();
      }

      List<String> cols = new ArrayList<>();
      List<String> milestones = new ArrayList<>();

      for(String fld : flds) {
         if(fld != null && data.indexOfHeader(fld) >= 0) {
            cols.add(fld);

            if(fld.equals(milestone) ||
               fld.equals(BrushDataSet.ALL_HEADER_PREFIX + milestone))
            {
               milestones.add(fld);
            }
         }
      }

      if(milestones.isEmpty()) {
         return edges;
      }

      GraphtDataSelector selector = time.getGraphDataSelector();
      int rows = data.getRowCount();
      long min = Long.MAX_VALUE;
      long max = Long.MIN_VALUE;

      for(int i = 0; i < rows; i++) {
         if(selector != null && !selector.accept(data, i, null)) {
            continue;
         }

         for(String col : cols) {
            if(data.getData(col, i) instanceof Date date) {
               min = Math.min(min, date.getTime());
               max = Math.max(max, date.getTime());
            }
         }
      }

      for(int i = 0; i < rows && min <= max; i++) {
         if(selector != null && !selector.accept(data, i, null)) {
            continue;
         }

         for(String col : milestones) {
            if(data.getData(col, i) instanceof Date date) {
               edges[0] = edges[0] || date.getTime() == min;
               edges[1] = edges[1] || date.getTime() == max;
            }
         }
      }

      return edges;
   }

   /**
    * Keep the milestone markers (not their labels) inside the real plot.
    */
   private void setMarkersInPlot() {
      for(int i = 0; i < graph.getElementCount(); i++) {
         if(graph.getElement(i) instanceof PointElement point &&
            "true".equals(point.getHint(PointElement.HINT_GANTT_MILESTONE)))
         {
            point.setHint(PointElement.HINT_MARKER_IN_PLOT, "true");
         }
      }
   }

   /**
    * The largest half-size in pixels of the milestone markers, as PointVO draws them.
    */
   private double getMilestoneHalfPx() {
      double half = 0;

      for(int i = 0; i < graph.getElementCount(); i++) {
         if(graph.getElement(i) instanceof PointElement point &&
            "true".equals(point.getHint(PointElement.HINT_GANTT_MILESTONE)))
         {
            half = Math.max(half, getMarkerHalfPx(point));
         }
      }

      return half;
   }

   /**
    * The half-size in pixels of a point's marker: PointVO's radius (the size plus half the
    * shape's minimum size, in whole pixels) and the half of the 2px outline stroke outside it.
    */
   static double getMarkerHalfPx(PointElement point) {
      ShapeFrame shapes = point.getShapeFrame();
      GShape shape = shapes instanceof StaticShapeFrame staticShape &&
         staticShape.getShape() != null ? staticShape.getShape() : GShape.FILLED_DIAMOND;

      // no marker is drawn
      if(shape == GShape.NIL) {
         return 0;
      }

      SizeFrame sizes = point.getSizeFrame();
      // a static size is the marker's size; a bound size reaches at most its largest
      double size = sizes == null ? 1
         : sizes instanceof StaticSizeFrame staticSize && staticSize.getField() == null
         ? staticSize.getSize() : sizes.getLargest();
      double radius = (short) (size + shape.getMinSize() / 2);

      return radius + (point.getOutlineColor() != null ? 1 : 0);
   }

   /**
    * The width of the widest compact month label with its year, as the axis formats it in the
    * locale.
    */
   static double widestMonthLabel(Font font, Locale locale) {
      Format full = new CompactDates(TimeScale.MONTH, locale).full(null);
      double widest = 0;

      for(int month = Calendar.JANUARY; month <= Calendar.DECEMBER; month++) {
         // any year; the month name sets the width
         String label = full.format(new GregorianCalendar(2026, month, 1).getTime());
         widest = Math.max(widest, GTool.stringWidth(new String[] { label }, font));
      }

      return widest;
   }

   @Override
   protected boolean isXConsumed(int chartType) {
      return false;
   }

   @Override
   protected boolean isYConsumed(int chartType) {
      return true;
   }

   @Override
   protected AxisDescriptor getAxisDescriptor(String col) {
      ChartRef ref = getChartRef(col, true, null);
      return ref == null ? new AxisDescriptor() : getAxisDescriptor0(ref);
   }

   @Override
   protected ChartRef getChartRef(String fld, boolean fullname, ChartRef[] refs) {
      ChartRef ref = super.getChartRef(fld, fullname, refs);

      if(ref == null) {
         GanttChartInfo ginfo = (GanttChartInfo) info;
         ChartRef[] grefs = { ginfo.getRTStartField(), ginfo.getRTEndField(),
                             ginfo.getRTMilestoneField(), ginfo.getRTProgressField(),
                             ginfo.getRTBaselineStartField(), ginfo.getRTBaselineEndField(),
                             ginfo.getRTTaskIdField(), ginfo.getRTPredecessorField(),
                             ginfo.getRTLinkTypeField(), ginfo.getRTLagField() };

         for(ChartRef gref : grefs) {
            if(gref != null && (fullname && GraphUtil.equalsName(gref, fld) ||
               !fullname && fld.equals(gref.getName())))
            {
               return gref;
            }
         }
      }

      return ref;
   }

   @Override
   protected Format getDefaultFormat(String[] cols) {
      GanttChartInfo ginfo = (GanttChartInfo) info;

      if(cols.length > 0 && ginfo.getRTStartField() != null &&
         Objects.equals(cols[0], ginfo.getRTStartField().getFullName()))
      {
         return XUtil.getDefaultDateFormat(DateRangeRef.DAY_DATE_GROUP);
      }

      return super.getDefaultFormat(cols);
   }

   @Override
   protected String getTimeTargetField() {
      String[] fields = getGanttFields();
      return fields.length > 0 ? fields[0] : null;
   }

   // get non-null gantt date fields (start, end, milestone, and on a modern chart baseline
   // start and end when both are bound), the fields of the time scale. progress (index 3) is
   // never on it, nor a lone baseline slot, which draws no strip.
   private String[] getGanttFields() {
      boolean baseline = vizContext.modern && ganttFields.size() > 5 &&
         ganttFields.get(4) != null && ganttFields.get(5) != null;

      return IntStream.range(0, ganttFields.size())
         .filter(i -> i <= 2 || (i == 4 || i == 5) && baseline)
         .mapToObj(ganttFields::get)
         .filter(Objects::nonNull).toArray(String[]::new);
   }

   private final List<String> ganttFields = new ArrayList<>();
   // the assembly the chart is drawn for, null when built from a chart info only
   private ChartVSAssemblyInfo chart;
   // the data has the summary rows of a collapsed level
   private boolean summary;
   // the Y dimensions of every level, before a collapse cuts the hidden ones
   private List<String> allYDims = List.of();
   // the deepest level of a chart whose axis has the level controls, -1 if it has none
   private int ganttLevel = -1;
}
