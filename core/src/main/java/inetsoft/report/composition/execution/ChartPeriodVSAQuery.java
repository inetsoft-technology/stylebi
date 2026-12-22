/*
 * This file is part of StyleBI.
 * Copyright (C) 2026  InetSoft Technology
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

import inetsoft.report.TableLens;
import inetsoft.report.internal.Util;
import inetsoft.report.internal.XNodeMetaTable;
import inetsoft.uql.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Date;

/**
 * Queries the measures of a date comparison chart over each of the two periods compared. It reads
 * the same table with the same filters as the chart, grouped by period only.
 */
class ChartPeriodVSAQuery extends ChartVSAQuery {
   ChartPeriodVSAQuery(ViewsheetSandbox box, String chart) {
      super(box, chart, false);
      setBrush(true);
      request = DateComparisonPeriodValues.Request.create(
         getZoomChart(), box.getViewsheet(), new Date());
   }

   /**
    * Get the {@link DateComparisonPeriodValues}, null if there is nothing to compare or no data.
    */
   @Override
   public Object getData() throws Exception {
      table = request == null ? null : getTableLens();

      if(table == null || Util.getNestedTable(table, XNodeMetaTable.class) != null) {
         return null;
      }

      table.moreRows(XTable.EOT);
      DateComparisonPeriodValues values = new DateComparisonPeriodValues(request);

      if(DateComparisonPeriodValues.isCut(table)) {
         LOG.info("The compared periods of {} are not shown, a row limit left out rows", vname);
      }
      else {
         values.readPeriods(table, period.getFullName());
      }

      return values;
   }

   @Override
   public boolean isDataCancelled(Object data) {
      return super.isDataCancelled(data) ||
         table != null && (AssetDataCache.isStopped(table) ||
         // a failed load also reports cancelled, see AssetDataCache.isDataSetCancelled()
         AssetDataCache.isCancelled(table) && AssetDataCache.getLoadException(table) == null);
   }

   /**
    * Get a copy of the chart that binds the period and the measures only.
    */
   @Override
   protected VSAssembly getAssembly() {
      if(assembly == null && request != null) {
         assembly = createAssembly(getZoomChart());
      }

      return assembly;
   }

   private ChartVSAssembly createAssembly(ChartVSAssembly chart) {
      DateComparisonPair pair = request.pair();
      ChartVSAssembly copy = (ChartVSAssembly) chart.clone();
      VSDataRef dateRef = chart.getVSChartInfo().getDateComparisonRef();
      period = (VSChartDimensionRef) ((VSChartDimensionRef) dateRef).clone();
      period.setNamedGroupInfo(null);
      period.setDcRange(false);
      period.setDcMergeGroup(null);
      period.setDates(null);
      period.setTimeSeries(false);
      period.setOrder(XConstants.SORT_ASC);
      period.setRankingOptionValue(XCondition.NONE + "");

      if(pair.isCustom()) {
         period.setNamedGroupInfo(DateComparisonUtil.createCustomRangeNameGroup(
            (CustomPeriods) pair.getComparison().getPeriods()));
      }
      else {
         period.setDateLevel(pair.getGroupLevel());
         DateComparisonUtil.setForceDcToDateWeekOfMonth(pair.getForceWeekOfMonth(), period);
      }

      VSChartInfo info = new DefaultVSChartInfo();
      info.setChartType(GraphTypes.CHART_BAR);
      info.setRTChartType(GraphTypes.CHART_BAR);
      info.setRTXFields(new ChartRef[] { period });
      info.setRTYFields(request.measures().stream()
         .map(measure -> (ChartRef) measure.ref().clone()).toArray(ChartRef[]::new));
      // drill filters skip a chart with date comparison applied
      info.setRuntimeDateComparisonRefs(new ChartRef[] { period });
      info.setDateComparisonRef(period);
      copy.setVSChartInfo(info);

      return copy;
   }

   @Override
   protected ChartVSAssembly getZoomChart() {
      return (ChartVSAssembly) super.getAssembly();
   }

   @Override
   protected TableAssembly getBoundTable(TableAssembly table) throws Exception {
      return box.getBoundTable(table, vname, "_period", request.pair().getComparison());
   }

   @Override
   protected void appendDateComparisonConditions(TableAssembly table) {
      box.appendDateComparisonConditions(vname, table, request.pair().getComparison());
   }

   /**
    * A range slider on the chart hides points by their own values, the period stays whole.
    */
   @Override
   protected ConditionList createPostConds() {
      return null;
   }

   @Override
   protected TableLens getDcMergeDateTableLens(TableLens base, TableAssembly table,
                                               AggregateInfo aggrInfo)
   {
      return base;
   }

   private final DateComparisonPeriodValues.Request request;
   private ChartVSAssembly assembly;
   private VSChartDimensionRef period;
   private TableLens table;

   private static final Logger LOG = LoggerFactory.getLogger(ChartPeriodVSAQuery.class);
}
