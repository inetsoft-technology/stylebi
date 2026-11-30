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
package inetsoft.web.composer.vs.objects.controller;

import inetsoft.report.composition.graph.calc.PercentCalc;
import inetsoft.uql.XCondition;
import inetsoft.uql.XConstants;
import inetsoft.uql.asset.AggregateFormula;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.viewsheet.VSAggregateRef;
import inetsoft.uql.viewsheet.VSCrosstabInfo;
import inetsoft.uql.viewsheet.VSDimensionRef;
import inetsoft.util.Tool;

import java.util.ArrayList;
import java.util.List;

/**
 * Finds the percentage columns of a crosstab whose percentage cannot be kept when the crosstab
 * is converted to a Freehand table (Bug #82462).
 * <p>
 * The converter only carries the aggregate's percentage option and the crosstab's "by"
 * direction over. That differs from the crosstab in these cases:
 * <ul>
 *    <li>The crosstab has a Top N / Bottom N ranking and does not show the total that the
 *    percentage is based on (the grand total of the axis the percentage is by). The crosstab then divides by the total of all data
 *    (<tt>CrossTabFilter.applyPercentage</tt> falls back to the unranked total map when the
 *    denominator pair is not displayed), while the Freehand percentage only divides by the
 *    groups that the ranking keeps (Bug #82408).</li>
 *    <li>The percentage lives only in the calculator: percent of a dimension, a calculator
 *    without percentage option, or a "by" direction different from the crosstab's.</li>
 * </ul>
 * Nothing is changed by this class, it only reports.
 */
final class CrosstabPercentLoss {
   private CrosstabPercentLoss() {
   }

   /**
    * Get the names of the runtime aggregates whose percentage is lost by the conversion.
    *
    * @param cinfo the crosstab info of the executed (runtime) crosstab.
    *
    * @return the full names of the aggregates, as shown in the crosstab, never null.
    */
   static List<String> findLostPercentColumns(VSCrosstabInfo cinfo) {
      List<String> names = new ArrayList<>();

      if(cinfo == null) {
         return names;
      }

      DataRef[] rows = cinfo.getRuntimeRowHeaders();
      DataRef[] cols = cinfo.getRuntimeColHeaders();
      DataRef[] aggrs = cinfo.getRuntimeAggregates();

      if(aggrs == null) {
         return names;
      }

      boolean ranking = hasRestrictingRanking(rows) || hasRestrictingRanking(cols);
      int perBy = cinfo.getPercentageByOption();

      for(DataRef ref : aggrs) {
         if(!(ref instanceof VSAggregateRef)) {
            continue;
         }

         VSAggregateRef aggr = (VSAggregateRef) ref;

         if(isLost(aggr, cinfo, rows, cols, ranking, perBy)) {
            String name = displayName(aggr);

            if(!names.contains(name)) {
               names.add(name);
            }
         }
      }

      return names;
   }

   /**
    * Get the name of the aggregate as the crosstab header shows it. The runtime column of an
    * aggregate over a pre-aggregated column is already wrapped by the formula, e.g. "Sum(Total)"
    * with formula Sum, and the full name would double the wrapper ("Sum(Sum(Total))") while the
    * header shows it once.
    */
   private static String displayName(VSAggregateRef aggr) {
      String name = aggr.getFullName();
      String column = aggr.getVSName();
      AggregateFormula formula = aggr.getFormula();
      String fname = formula == null ? null : formula.getFormulaName();

      if(fname != null && column.startsWith(fname + "(") && column.endsWith(")")) {
         String prefix = aggr.getCalculator() == null ? "" : aggr.getCalculator().getPrefix();
         name = prefix + column;
      }

      return name;
   }

   private static boolean isLost(VSAggregateRef aggr, VSCrosstabInfo cinfo, DataRef[] rows,
                                 DataRef[] cols, boolean ranking, int perBy)
   {
      int option = aggr.getPercentageOption();
      PercentCalc calc = aggr.getCalculator() instanceof PercentCalc ?
         (PercentCalc) aggr.getCalculator() : null;

      if(option == XConstants.PERCENTAGE_NONE && calc == null) {
         return false;
      }

      if(calc != null) {
         // the converter only reads the percentage option, so a percentage that is only
         // carried by the calculator (or by a different dimension/direction) is dropped
         if(option == XConstants.PERCENTAGE_NONE || !Tool.isEmptyString(calc.getColumnName())) {
            return true;
         }

         if(!Tool.isEmptyString(calc.getPercentageByValue()) &&
            calc.getPercentageByOption() != perBy)
         {
            return true;
         }
      }

      if(!ranking) {
         return false;
      }

      boolean grand = option == XConstants.PERCENTAGE_OF_GRANDTOTAL ||
         option == XConstants.PERCENTAGE_OF_ROW_GRANDTOTAL ||
         option == XConstants.PERCENTAGE_OF_COL_GRANDTOTAL;
      boolean group = option == XConstants.PERCENTAGE_OF_GROUP ||
         option == XConstants.PERCENTAGE_OF_ROW_GROUP ||
         option == XConstants.PERCENTAGE_OF_COL_GROUP;

      if(!grand && !group) {
         return false;
      }

      boolean byRow = perBy == XConstants.PERCENTAGE_BY_ROW;
      boolean byCol = perBy == XConstants.PERCENTAGE_BY_COL;

      if(!byRow && !byCol) {
         return false;
      }

      return !denominatorShown(cinfo, byRow ? rows : cols, byRow, group);
   }

   /**
    * Check if the total the crosstab divides by is displayed, which is the case where the
    * crosstab takes the denominator from the displayed (ranked) groups, like Freehand.
    * See <tt>CrossTabFilter.applyPercentage</tt> and the displayed-pair conditions in
    * <tt>CrossTabFilter.genTuples</tt>.
    * <p>
    * A crosstab without headers on an axis gets one dummy header (<tt>colh = {-1}</tt>), so
    * the pairs are built the same way with or without headers on the other axis. By rows, the
    * denominator pair replaces the row tuple by the empty tuple (the parent tuple for percent
    * of group) and keeps the cell's column tuple, i.e. it is the row grand total pair
    * <tt>pctotal[ic]</tt>, displayed iff <tt>!supRowGrandTotal &amp;&amp;
    * !supColGroupTotal(ic)</tt>; the column subtotal flag is false for every column that has a
    * displayed cell. So only the row grand total matters, whether there are column headers or
    * not, and the column grand total is irrelevant. Percent of group additionally needs the
    * subtotal of every outer row dimension, because the parent tuple of a cell of an inner
    * dimension is that subtotal (<tt>prc[ic][ir - 1]</tt>). By columns is the mirror image.
    *
    * @param axis  the headers of the axis the percentage is by.
    * @param byRow true if the axis is the row axis.
    * @param group true if the percentage is of group (parent total), false if of grand total.
    */
   private static boolean denominatorShown(VSCrosstabInfo cinfo, DataRef[] axis, boolean byRow,
                                           boolean group)
   {
      if(!(byRow ? cinfo.isRowTotalVisible() : cinfo.isColTotalVisible())) {
         return false;
      }

      if(group) {
         for(int i = 0; i < axis.length - 1; i++) {
            if(axis[i] instanceof VSDimensionRef && !((VSDimensionRef) axis[i]).isSubTotalVisible())
            {
               return false;
            }
         }
      }

      return true;
   }

   /**
    * Check if a ranking changes the groups that a Freehand percentage divides by. Follows
    * <tt>VSTableConverter.fixTopN</tt>: the Others group is kept only on the innermost
    * dimension of an axis, so a ranking with Others on any other dimension is restricting too.
    */
   private static boolean hasRestrictingRanking(DataRef[] dims) {
      if(dims == null) {
         return false;
      }

      for(int i = 0; i < dims.length; i++) {
         if(!(dims[i] instanceof VSDimensionRef)) {
            continue;
         }

         VSDimensionRef dim = (VSDimensionRef) dims[i];
         int option = dim.getRankingOption();

         if(option != XCondition.TOP_N && option != XCondition.BOTTOM_N) {
            continue;
         }

         if(dim.getRankingN() <= 0 || Tool.isEmptyString(dim.getRankingCol())) {
            continue;
         }

         if(!dim.isGroupOthers() || i != dims.length - 1) {
            return true;
         }
      }

      return false;
   }
}
