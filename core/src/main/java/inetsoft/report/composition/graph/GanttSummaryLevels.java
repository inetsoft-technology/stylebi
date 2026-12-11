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
package inetsoft.report.composition.graph;

import inetsoft.graph.data.DataSet;
import inetsoft.graph.element.GraphtDataSelector;
import inetsoft.sree.SreeEnv;
import inetsoft.uql.XCube;
import inetsoft.uql.viewsheet.XDimensionRef;
import inetsoft.uql.viewsheet.graph.ChartRef;
import inetsoft.uql.viewsheet.graph.VSChartInfo;
import inetsoft.uql.viewsheet.internal.VSUtil;

import java.util.ArrayList;
import java.util.List;

/**
 * The rules of the collapsible Gantt groups: which charts can collapse their Y levels, what a
 * collapsed level shows, and the selectors that split the summary rows from the task rows.
 */
public final class GanttSummaryLevels {
   private GanttSummaryLevels() {
   }

   /**
    * Check if a chart draws its collapsed level as summary bars. A brushed chart draws fully
    * expanded, as its all-data pass has no summary rows.
    */
   static boolean isEligible(VSChartInfo info, boolean modern, boolean brushed) {
      return isEligible(info, null, modern, brushed);
   }

   /**
    * Check if a chart draws its collapsed level as summary bars.
    * @param cube the cube of the chart's source, null if none.
    */
   static boolean isEligible(VSChartInfo info, XCube cube, boolean modern, boolean brushed) {
      return !brushed && collapseAllowed(info, cube, modern);
   }

   /**
    * Check if the Y levels of a chart can collapse: a modern chart with at least 2 Y
    * dimensions, none of which has a cube or date-level drill.
    */
   public static boolean collapseAllowed(VSChartInfo info, boolean modern) {
      return collapseAllowed(info, null, modern);
   }

   /**
    * Check if the Y levels of a chart can collapse.
    * @param cube the cube of the chart's source, null if none. Without it only a date-level
    *             drill is found.
    */
   public static boolean collapseAllowed(VSChartInfo info, XCube cube, boolean modern) {
      if(!modern || info == null) {
         return false;
      }

      ChartRef[] refs = info.getRTYFields();
      int dims = 0;

      for(ChartRef ref : refs) {
         if(!(ref instanceof XDimensionRef)) {
            continue;
         }

         // the existing drill keeps the field, and collapse is off for the chart
         if(!VSUtil.getChartDrillOp(info, cube, ref.getFullName(), refs).isEmpty()) {
            return false;
         }

         dims++;
      }

      return dims >= 2;
   }

   /**
    * The drill controls of a Y field on the axis: "-" collapses to the field, "+" expands one
    * level, "" for neither. A field past the deepest level is hidden and has no control.
    * @param index the position of the field among the Y fields, outermost 0.
    * @param deepestLevel the deepest level shown.
    * @param count the number of Y fields.
    */
   public static String axisOp(int index, int deepestLevel, int count) {
      return (index < deepestLevel ? "-" : "") +
         (index == deepestLevel && index < count - 1 ? "+" : "");
   }

   /**
    * The deepest level after a drill on a Y field's control, the same level when the field has no
    * such control.
    * @param deepestLevel the deepest level shown.
    * @param index the position of the field among the Y fields, outermost 0.
    * @param drillUp true for the "-" control, false for the "+" control.
    * @param count the number of Y fields.
    */
   public static int nextLevel(int deepestLevel, int index, boolean drillUp, int count) {
      if(drillUp) {
         return index < deepestLevel ? index : deepestLevel;
      }

      return index == deepestLevel && index < count - 1 ? index + 1 : deepestLevel;
   }

   /**
    * Check if the summary view draws the milestones of the hidden rows on their parent's row.
    * The one switch for them; default on.
    */
   static boolean isMilestonesInSummary() {
      return !"false".equalsIgnoreCase(SreeEnv.getProperty("gantt.summary.milestones", "true"));
   }

   /**
    * The Y dimensions shown at a level: the first deepestLevel + 1.
    */
   static List<String> visibleYDims(List<String> ydims, int deepestLevel) {
      return new ArrayList<>(ydims.subList(0, Math.max(0, Math.min(deepestLevel + 1,
                                                                    ydims.size()))));
   }

   /**
    * Selects the summary rows (summary true) or the task rows (summary false).
    */
   static final class RowSelector implements GraphtDataSelector {
      RowSelector(boolean summary) {
         this(summary, null);
      }

      /**
       * @param next the selector the selected rows must pass too, asked only about them, or
       *             null for none.
       */
      RowSelector(boolean summary, GraphtDataSelector next) {
         this.summary = summary;
         this.next = next;
      }

      @Override
      public boolean accept(DataSet data, int row, String[] fields) {
         return GanttSummaryDataSet.isSummary(data, row) == summary &&
            (next == null || next.accept(data, row, fields));
      }

      private final boolean summary;
      private final GraphtDataSelector next;
   }
}
