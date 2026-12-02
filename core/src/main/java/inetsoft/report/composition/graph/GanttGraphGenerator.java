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

import inetsoft.graph.coord.Coordinate;
import inetsoft.graph.coord.RectCoord;
import inetsoft.graph.data.DataSet;
import inetsoft.graph.guide.axis.CompactDates;
import inetsoft.graph.internal.GTool;
import inetsoft.graph.scale.Scale;
import inetsoft.graph.scale.TimeScale;
import inetsoft.uql.VariableTable;
import inetsoft.uql.asset.DateRangeRef;
import inetsoft.uql.util.XUtil;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VSDensityDefaults;
import inetsoft.util.*;

import java.awt.*;
import java.text.Format;
import java.util.List;
import java.util.*;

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
      addGanttFields();
      checkValidity();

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
      graph.setCoordinate(graphCoord);
   }

   /**
    * Add all the y measures.
    */
   private void addGanttFields() {
      GanttChartInfo ginfo = (GanttChartInfo) info;
      ChartRef[] chartRefs = { ginfo.getRTStartField(), ginfo.getRTEndField(),
                             ginfo.getRTMilestoneField() };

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
            time.setEndPadRatio(endPadRatio(padding.right, plot));

            CompositeTextFormat format = getAxisLabelFormat(
               getAxisDescriptor(time, "y"), time.getFields(), false);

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
    * The range fraction that makes a pad of padPx pixels on an axis of plotPx pixels.
    */
   static double endPadRatio(double padPx, double plotPx) {
      return plotPx > 2 * padPx ? padPx / (plotPx - padPx) : 0;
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
                             ginfo.getRTMilestoneField() };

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

   // get non-null gantt fields.
   private String[] getGanttFields() {
      return ganttFields.stream().filter(Objects::nonNull).toArray(String[]::new);
   }

   private final List<String> ganttFields = new ArrayList<>();
}
