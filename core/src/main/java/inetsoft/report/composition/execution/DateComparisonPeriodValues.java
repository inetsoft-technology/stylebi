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
import inetsoft.report.composition.graph.SeriesNames;
import inetsoft.report.internal.Util;
import inetsoft.uql.*;
import inetsoft.uql.asset.AggregateFormula;
import inetsoft.uql.asset.DCNamedGroupInfo;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.*;

import java.util.*;

/**
 * The value of each axis measure of a date comparison chart in the newest period and in the
 * period it is compared with, each over the whole period.
 */
public final class DateComparisonPeriodValues {
   DateComparisonPeriodValues(Request request) {
      this.request = request;
   }

   /**
    * Get the value in the newest period.
    *
    * @param measure the full name of the measure, or null for the chart's first one.
    *
    * @return the value, or null if there is none.
    */
   public Double getCurrent(String measure) {
      return get(current, measure);
   }

   /**
    * Get the value in the period compared with, null if there is none.
    */
   public Double getPrior(String measure) {
      return get(prior, measure);
   }

   /**
    * Get the newest value minus the earlier one, null if either is missing.
    */
   public Double getChange(String measure) {
      Double value = getCurrent(measure);
      Double base = getPrior(measure);

      return value == null || base == null ? null : finite(value - base);
   }

   /**
    * Get the change as a fraction of the earlier value, signed as the chart's own percent of
    * change. Null if either value is missing or the earlier one is zero.
    */
   public Double getPercentChange(String measure) {
      Double change = getChange(measure);
      Double base = getPrior(measure);

      return change == null || base == 0 ? null : finite(change / base);
   }

   /**
    * Check if the chart has the measure on an axis.
    */
   public boolean hasMeasure(String measure) {
      return request.find(measure) != null;
   }

   private Double get(Map<String, Double> values, String measure) {
      Measure found = request.find(measure);
      return found == null ? null : values.get(found.column());
   }

   private static Double finite(double value) {
      return Double.isFinite(value) ? value : null;
   }

   /**
    * Get a text that differs when the dates or the measures of the comparison do.
    */
   String getSignature() {
      return request.signature();
   }

   /**
    * Read the rows of a query grouped by period.
    *
    * @param table  the result of the query.
    * @param period the name of the column that tells the period.
    */
   void readPeriods(XTable table, String period) {
      int periodCol = Util.findColumn(table, period);

      for(Measure measure : request.measures()) {
         int col = Util.findColumn(table, measure.column());

         for(int r = table.getHeaderRowCount(); periodCol >= 0 && col >= 0 && table.moreRows(r); r++) {
            Double value = number(table.getObject(r, col));
            Object key = table.getObject(r, periodCol);

            if(value == null) {
               continue;
            }

            if(DateComparisonPair.isPeriod(request.pair().getNewestKey(), key)) {
               current.put(measure.column(), value);
            }
            else if(DateComparisonPair.isPeriod(request.pair().getComparedKey(), key)) {
               prior.put(measure.column(), value);
            }
         }
      }
   }

   private static Double number(Object value) {
      return value instanceof Number ? finite(((Number) value).doubleValue()) : null;
   }

   /**
    * Add up the points of the chart. Only for a chart that {@link Request#canAddPoints} allows.
    *
    * @param table the rows the chart is plotted from.
    *
    * @return the values, or null if the rows can't give them.
    */
   static DateComparisonPeriodValues addPoints(Request request, VSChartInfo info, TableLens table) {
      if(table == null) {
         return null;
      }

      table.moreRows(XTable.EOT);

      if(AssetDataCache.isCancelled(table) || AssetDataCache.isStopped(table) || isCut(table)) {
         return null;
      }

      Object[] keys = new Object[2];
      int periodCol = findPointPeriods(request, info, table, keys);

      if(periodCol < 0) {
         return null;
      }

      DateComparisonPeriodValues values = new DateComparisonPeriodValues(request);

      for(Measure measure : request.measures()) {
         int col = Util.findColumn(table, measure.column());

         if(col < 0) {
            return null;
         }

         for(int r = table.getHeaderRowCount(); table.moreRows(r); r++) {
            Double value = number(table.getObject(r, col));
            Object period = table.getObject(r, periodCol);

            if(value == null) {
               continue;
            }

            if(DateComparisonPair.isPeriod(keys[0], period)) {
               values.current.merge(measure.column(), value, measure::add);
            }
            else if(DateComparisonPair.isPeriod(keys[1], period)) {
               values.prior.merge(measure.column(), value, measure::add);
            }
         }
      }

      return values;
   }

   /**
    * Find the column of the chart's rows that tells their period.
    *
    * @param keys set to the group values of the newest and the compared period.
    */
   private static int findPointPeriods(Request request, VSChartInfo info, TableLens table,
                                       Object[] keys)
   {
      DateComparisonPair pair = request.pair();
      VSDataRef dateRef = info.getDateComparisonRef();
      List<Object> refs = new ArrayList<>(Arrays.asList(info.getRTFields()));
      refs.addAll(Arrays.asList(info.getDcTempGroups()));

      for(Object ref : refs) {
         if(!(ref instanceof VSDimensionRef dim) || dateRef == null ||
            !Objects.equals(dim.getName(), dateRef.getName()) || dim.getDcMergeGroup() != null)
         {
            continue;
         }

         boolean named = dim.isNameGroup();

         if(pair.isCustom()) {
            if(!named || !dim.isDcRange()) {
               continue;
            }

            keys[0] = request.newestLabel();
            keys[1] = request.comparedLabel();
         }
         else {
            Integer week = dim.getForceDcToDateWeekOfMonth();

            if(named || dim.getDateLevel() != pair.getGroupLevel() ||
               dim.isFullWeekDateLevel() && (week == null ? -1 : week) != pair.getForceWeekOfMonth())
            {
               continue;
            }

            keys[0] = pair.getNewestKey();
            keys[1] = pair.getComparedKey();
         }

         int col = Util.findColumn(table, dim.getFullName());

         if(col >= 0) {
            return col;
         }
      }

      return -1;
   }

   /**
    * Check if a row limit left out rows of the table or of the rows it aggregates.
    */
   static boolean isCut(TableLens table) {
      if(Util.getAppliedMaxRows(table) > 0) {
         return true;
      }

      Map<?, ?> hints = Util.getHintBasedMaxRow(table);

      if(hints == null) {
         return false;
      }

      return hints.get(Util.SUB_MAX_ROW_KEY) != null ||
         hints.get(Util.HINT_MAX_ROW_KEY) instanceof Integer limit && limit > 0 &&
         (table.getRowCount() - table.getHeaderRowCount() >= limit ||
            Util.isAggregateSourceLimited(table, limit));
   }

   /**
    * A measure to compare.
    *
    * @param column the full name without a calculation, the name of its query column.
    * @param names  the names it is known by.
    * @param ref    a copy without calculation, percentage and discrete.
    */
   record Measure(String column, Set<String> names, VSChartAggregateRef ref) {
      private String formula() {
         return ref.getFormula().getFormulaName();
      }

      private boolean addable() {
         return ADDABLE.contains(formula()) && ref.getSecondaryColumn() == null &&
            !VSUtil.isAggregateCalc(ref.getDataRef());
      }

      private double add(double value1, double value2) {
         return AggregateFormula.MIN.getFormulaName().equals(formula()) ? Math.min(value1, value2) :
            AggregateFormula.MAX.getFormulaName().equals(formula()) ? Math.max(value1, value2) :
            value1 + value2;
      }
   }

   /**
    * What to get the values of.
    *
    * @param pair          the two periods.
    * @param dc            the comparison in effect on the chart.
    * @param measures      the measures by their order on the axes.
    * @param newestLabel   the chart's name of the newest custom range, null for other periods.
    * @param comparedLabel the chart's name of the compared custom range.
    * @param signature     a text that differs when the dates, their column or the measures do.
    */
   record Request(DateComparisonPair pair, DateComparisonInfo dc, List<Measure> measures,
                  String newestLabel, String comparedLabel, String signature)
   {
      /**
       * @return the request, or null if the chart has nothing to compare.
       */
      static Request create(ChartVSAssembly chart, Viewsheet vs, Date now) {
         ChartVSAssemblyInfo info = chart == null ? null : chart.getChartInfo();

         if(info == null || !DateComparisonUtil.appliedDateComparison(info) ||
            VSAQuery.getCubeType(chart) != null)
         {
            return null;
         }

         DateComparisonInfo dc = DateComparisonUtil.getDateComparison(info, vs);
         DateComparisonPair pair = DateComparisonPair.create(dc, now);
         List<Measure> measures = pair == null ? List.of() : findMeasures(info.getVSChartInfo());

         if(measures.isEmpty()) {
            return null;
         }

         String[] labels = pair.isCustom() ? findLabels(dc, pair) : new String[2];
         VSDataRef date = info.getVSChartInfo().getDateComparisonRef();
         StringBuilder signature = new StringBuilder(pair.getSignature())
            .append('|').append(date == null ? null : date.getName());

         for(Measure measure : measures) {
            VSChartAggregateRef ref = measure.ref();
            signature.append('|').append(measure.names()).append(ref.getName()).append('/')
               .append(ref.getFormula().getFormulaName()).append('/').append(ref.getN())
               .append('/').append(ref.getSecondaryColumn());
         }

         signature.append('|').append(VSUtil.getShrinkUnionKey(vs));
         return new Request(pair, dc, measures, labels[0], labels[1], signature.toString());
      }

      private static List<Measure> findMeasures(VSChartInfo info) {
         Map<String, Measure> measures = new LinkedHashMap<>();
         List<ChartRef> refs = new ArrayList<>();
         // the order of the chart's own query, measures of the y axis first
         refs.addAll(Arrays.asList(info.getRTYFields()));
         refs.addAll(Arrays.asList(info.getRTXFields()));

         for(ChartRef ref : refs) {
            if(!(ref instanceof VSChartAggregateRef aggregate) || !aggregate.isAggregateEnabled()) {
               continue;
            }

            String column = aggregate.getFullName(false);

            if(!measures.containsKey(column)) {
               VSChartAggregateRef copy = (VSChartAggregateRef) aggregate.clone();
               copy.setCalculator(null);
               copy.setDiscrete(false);
               copy.setPercentageOptionValue(XConstants.PERCENTAGE_NONE + "");
               copy.setColorField(null);
               copy.setShapeField(null);
               copy.setSizeField(null);
               copy.setTextField(null);
               measures.put(column, new Measure(column, new TreeSet<>(Set.of(column)), copy));
            }

            String dynamic = SeriesNames.dynamicName(aggregate);

            if(dynamic != null) {
               measures.get(column).names().add(dynamic);
            }
         }

         for(ChartRef[] fields : new ChartRef[][] { info.getYFields(), info.getXFields() }) {
            for(ChartRef ref : fields) {
               if(ref instanceof VSChartAggregateRef aggregate) {
                  Measure measure = measures.get(aggregate.getFullName(false));

                  if(measure != null) {
                     measure.names().add(SeriesNames.keyName(aggregate));
                  }
               }
            }
         }

         return new ArrayList<>(measures.values());
      }

      private static String[] findLabels(DateComparisonInfo dc, DateComparisonPair pair) {
         CustomPeriods periods = (CustomPeriods) dc.getPeriods();
         List<DatePeriod> ranges = periods.getDatePeriods(true);
         String[] labels = new String[2];

         if(ranges.contains(null)) {
            return labels;
         }

         List<String> names = DCNamedGroupInfo.getCustomPeriodLabels(ranges);

         for(int i = 0; i < ranges.size(); i++) {
            DatePeriod range = ranges.get(i);

            // a day in two ranges is plotted in one of them only
            for(int j = 0; j < i; j++) {
               if(!range.getStart().after(ranges.get(j).getEnd()) &&
                  !ranges.get(j).getStart().after(range.getEnd()))
               {
                  return new String[2];
               }
            }

            if(range.getStart().equals(pair.getNewestStart())) {
               labels[0] = names.get(i);
            }
            else if(range.getStart().equals(pair.getComparedStart())) {
               labels[1] = names.get(i);
            }
         }

         return labels;
      }

      private Measure find(String name) {
         if(name == null) {
            return measures.get(0);
         }

         return measures.stream().filter(m -> m.names().contains(name)).findFirst().orElse(null);
      }

      /**
       * Check if the points of the chart can give the values: each row of the two periods is
       * in exactly one point, and the measures of points can be added up.
       */
      boolean canAddPoints(ChartVSAssembly chart) {
         VSChartInfo info = chart.getVSChartInfo();

         if(!measures.stream().allMatch(Measure::addable) ||
            pair.isCustom() && (newestLabel == null || comparedLabel == null) ||
            !pair.isCustom() && !plotsComparedPeriod() ||
            info.getRTFieldGroups(info.getDcTempGroups()).size() > 1 ||
            !info.getRTDiscreteAggregates().isEmpty())
         {
            return false;
         }

         for(VSDataRef ref : info.getRTFields()) {
            if(ref instanceof VSDimensionRef dim &&
               dim.getRankingOption() != XCondition.NONE ||
               ref instanceof VSAggregateRef aggregate &&
               aggregate.getPercentageOption() != XConstants.PERCENTAGE_NONE)
            {
               return false;
            }
         }

         return true;
      }

      private boolean plotsComparedPeriod() {
         StandardPeriods periods = (StandardPeriods) dc.getPeriods();
         return dc.getComparisonOption() != DateComparisonInfo.VALUE || periods.isInclusive() ||
            periods.getPreCount() > 1;
      }
   }

   private static final Set<String> ADDABLE = Set.of(
      AggregateFormula.SUM.getFormulaName(), AggregateFormula.COUNT_ALL.getFormulaName(),
      AggregateFormula.MIN.getFormulaName(), AggregateFormula.MAX.getFormulaName());

   private final Request request;
   private final Map<String, Double> current = new HashMap<>();
   private final Map<String, Double> prior = new HashMap<>();
}
