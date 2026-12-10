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

import inetsoft.graph.data.AbstractDataSet;
import inetsoft.graph.data.AbstractDataSetFilter;
import inetsoft.graph.data.DataSet;
import inetsoft.util.Catalog;

import java.util.Comparator;
import java.util.List;

/**
 * A Gantt data set with one summary row appended per group. The graph engine has one data set
 * shared by every element, so the summary rows live beside the task rows and are told apart by
 * the {@link #ROLE_COLUMN} column, which element selectors read.
 */
public final class GanttSummaryDataSet extends AbstractDataSetFilter {
   /** "summary" on a summary row, null on a task row. */
   static final String ROLE_COLUMN = "__gantt_summary_role";
   /** The task count (Integer) on a summary row, null on a task row. */
   public static final String COUNT_COLUMN = "__gantt_summary_count";
   /** The summary label ("3 tasks") on a summary row, null on a task row. */
   static final String LABEL_COLUMN = "__gantt_summary_label";
   static final String SUMMARY = "summary";

   /**
    * @param base          the task data set.
    * @param summaries     the summaries to append, one row each.
    * @param groupDims     the group columns the summary keys correspond to, in key order.
    * @param progress      the progress column, null if unbound.
    * @param baselineStart the baseline start column, null if unbound.
    * @param baselineEnd   the baseline end column, null if unbound.
    */
   GanttSummaryDataSet(DataSet base, List<GanttSummaryRollup.Summary> summaries,
                       List<String> groupDims, String start, String end, String progress,
                       String baselineStart, String baselineEnd)
   {
      super(base);

      this.summaries = summaries;
      this.groupDims = groupDims;
      this.start = start;
      this.end = end;
      this.progress = progress;
      this.baselineStart = baselineStart;
      this.baselineEnd = baselineEnd;
      this.bcol = base.getColCount();
      this.brow = base.getRowCount();
   }

   /**
    * The same summary rows appended to another task data set: a chart whose script sets or
    * reads its data set is plotted with the script's data set, which has no summary rows.
    * @param base the script's data set.
    */
   GanttSummaryDataSet create(DataSet base) {
      // make sure added dimensions and measures are not lost. (73088)
      if(getDataSet() instanceof ExpandableDataSet expandable) {
         base = expandable.create(base);
      }

      return new GanttSummaryDataSet(base, summaries, groupDims, start, end, progress,
                                     baselineStart, baselineEnd);
   }

   /**
    * Check if a row is a summary row. Reads the role column through any wrapping data set.
    */
   static boolean isSummary(DataSet data, int row) {
      return data.indexOfHeader(ROLE_COLUMN) >= 0 && SUMMARY.equals(data.getData(ROLE_COLUMN, row));
   }

   /**
    * The base row of a task row. A summary row has none: it gets a negative row of its own,
    * -2 for the first summary, -3 for the next, and so on (never -1), so each summary bar, its
    * label and its region are told apart by their row (the client keys hover by row and
    * column), while a negative row still reads as no base row.
    */
   @Override
   public int getBaseRow(int r) {
      return r < brow ? r : -(r - brow + 2);
   }

   @Override
   public int getBaseCol(int c) {
      return c < bcol ? c : -1;
   }

   @Override
   protected Object getData0(int col, int row) {
      DataSet base = getDataSet();

      if(col >= bcol) {
         if(row < brow) {
            return null;
         }

         GanttSummaryRollup.Summary summary = summaries.get(row - brow);

         switch(col - bcol) {
         case 0:
            return SUMMARY;
         case 1:
            return summary.taskCount();
         default:
            // worded as the tooltip's "Summary of N tasks"
            Catalog catalog = Catalog.getCatalog();
            return summary.taskCount() == 1 ? catalog.getString("1 task")
               : catalog.getString("{0} tasks", summary.taskCount());
         }
      }

      if(row < brow) {
         return base.getData(col, row);
      }

      GanttSummaryRollup.Summary summary = summaries.get(row - brow);
      String header = base.getHeader(col);

      // a script-built data set may have no header for a column
      if(header == null) {
         return null;
      }

      int key = groupDims.indexOf(header);

      if(key >= 0) {
         return key < summary.keys().size() ? summary.keys().get(key) : null;
      }

      if(header.equals(start)) {
         return summary.start();
      }

      if(header.equals(end)) {
         return summary.end();
      }

      if(header.equals(baselineStart)) {
         return summary.baselineStart();
      }

      if(header.equals(baselineEnd)) {
         return summary.baselineEnd();
      }

      if(header.equals(progress)) {
         return summary.progress();
      }

      return null;
   }

   @Override
   protected Comparator getComparator0(String col) {
      return isNewColumn(col) ? null : super.getComparator0(col);
   }

   @Override
   protected int getRowCount0() {
      return brow + summaries.size();
   }

   @Override
   protected int getRowCountUnprojected0() {
      return getRowCount0();
   }

   @Override
   protected int getColCount0() {
      return bcol + 3;
   }

   @Override
   protected int indexOfHeader0(String col, boolean all) {
      DataSet base = getDataSet();
      int idx = base instanceof AbstractDataSet ? base.indexOfHeader(col, all)
         : base.indexOfHeader(col);

      if(idx >= 0) {
         return idx;
      }

      return ROLE_COLUMN.equals(col) ? bcol : COUNT_COLUMN.equals(col) ? bcol + 1 :
         LABEL_COLUMN.equals(col) ? bcol + 2 : -1;
   }

   @Override
   protected String getHeader0(int col) {
      if(col < bcol) {
         return getDataSet().getHeader(col);
      }

      return col == bcol ? ROLE_COLUMN : col == bcol + 1 ? COUNT_COLUMN : LABEL_COLUMN;
   }

   @Override
   protected Class getType0(String col) {
      return COUNT_COLUMN.equals(col) ? Integer.class : isNewColumn(col) ? String.class :
         getDataSet().getType(col);
   }

   @Override
   protected boolean isMeasure0(String col) {
      return !isNewColumn(col) && getDataSet().isMeasure(col);
   }

   private static boolean isNewColumn(String col) {
      return ROLE_COLUMN.equals(col) || COUNT_COLUMN.equals(col) || LABEL_COLUMN.equals(col);
   }

   private final List<GanttSummaryRollup.Summary> summaries;
   private final List<String> groupDims;
   private final String start;
   private final String end;
   private final String progress;
   private final String baselineStart;
   private final String baselineEnd;
   private final int bcol;
   private final int brow;
}
