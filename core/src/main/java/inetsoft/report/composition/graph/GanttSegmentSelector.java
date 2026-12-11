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

import java.lang.ref.WeakReference;
import java.util.*;
import java.util.function.Supplier;

/**
 * Selects one row per Gantt bar segment for the bar element. With a milestone bound, a task
 * has a row per milestone and each repeats the task's Start and End; rows that differ only in
 * the milestone (its date and the fields that belong to the milestone, such as its name) draw
 * one bar instead of N stacked copies. Rows that differ in anything else the bar can show (the
 * Start or End, a color field that colors the bars, another dimension) are separate bars and
 * all draw, so two bars of one task (a plan and an actual) never hide each other. The
 * milestone element does not use this selector and still sees every row.
 * <p>
 * "First" is the first row the element asks about in a dataset, which is the first row in
 * the element's drawing order (the element walks its rows in order). Answers are remembered
 * per dataset instance, so asking about a row again gives the same answer.
 * <p>
 * Given the Start, End and milestone columns, a row draws no bar when its End is blank (there
 * is nothing to draw; End is the bar's base var, which GraphElement.scale() does not map, so
 * without this the bar is still created with a NaN base and takes a sub-lane), or when Start equals
 * End and the row has a milestone value: that row is a milestone, drawn by its diamond only.
 * A zero-length bar there would take a sub-lane of the task's line and push the task's bar off
 * the line the diamond sits on. Such rows are left out before the segment key is taken, so a
 * zero-duration row without a milestone value still draws (as a tick).
 * <p>
 * Given the Baseline Start and End columns (both bound), such a row that has both baseline
 * values is kept for its strip: it is a segment of its own, and {@link #isStripOnly} tells the
 * bar element it has no bar to draw. Unless its task already draws a bar with the same baseline
 * (equal in the task dimensions and the two baseline dates, the key IntervalElement uses too):
 * that bar's strip stands for it, so the row is left out and takes no sub-lane next to the bar.
 * The no-bar rows of one task with one baseline are one strip-only segment, whatever their
 * other fields (such as the milestone's Start and End, or a blank Progress). A no-bar row whose
 * baseline differs from every bar of its task stays a segment of its own.
 */
final class GanttSegmentSelector implements GraphtDataSelector {
   /**
    * @param keys the columns that identify a segment: the task dimensions, Start and End.
    */
   GanttSegmentSelector(String[] keys) {
      this(keys, null, null, null);
   }

   /**
    * @param keys the columns that identify a segment: the task dimensions, Start and End.
    * @param start the Start column, or null.
    * @param end the End column, or null.
    * @param milestone the milestone column, or null.
    */
   GanttSegmentSelector(String[] keys, String start, String end, String milestone) {
      this(keys, null, start, end, milestone, null, null, null);
   }

   /**
    * @param ignored the columns that belong to the milestone, which rows of one bar may differ
    *                in. A row is a repeat of another when every other column is equal. It is
    *                called once per dataset, after the elements' frames are final.
    * @param start the Start column, or null.
    * @param end the End column, or null.
    * @param milestone the milestone column, or null.
    */
   GanttSegmentSelector(Supplier<Set<String>> ignored, String start, String end,
                        String milestone)
   {
      this(ignored, start, end, milestone, null, null, null);
   }

   /**
    * @param ignored the columns that belong to the milestone, see above.
    * @param start the Start column, or null.
    * @param end the End column, or null.
    * @param milestone the milestone column, or null.
    * @param baselineStart the Baseline Start column, null when the two are not both bound.
    * @param baselineEnd the Baseline End column, null when the two are not both bound.
    * @param dims the task dimensions, which with the two baseline columns identify a task and
    *             its baseline. It is called once per dataset. Null for none.
    */
   GanttSegmentSelector(Supplier<Set<String>> ignored, String start, String end,
                        String milestone, String baselineStart, String baselineEnd,
                        Supplier<List<String>> dims)
   {
      this(null, ignored, start, end, milestone, baselineStart, baselineEnd, dims);
   }

   private GanttSegmentSelector(String[] keys, Supplier<Set<String>> ignored, String start,
                                String end, String milestone, String baselineStart,
                                String baselineEnd, Supplier<List<String>> dims)
   {
      this.keys = keys;
      this.ignored = ignored;
      this.start = start;
      this.end = end;
      this.milestone = milestone;
      this.baselineStart = baselineStart;
      this.baselineEnd = baselineEnd;
      this.dims = dims;
   }

   @Override
   public synchronized boolean accept(DataSet data, int row, String[] fields) {
      prepare(data);

      if(isNoBar(data, row) && !hasBaseline(data, row)) {
         return false;
      }

      // a row with no bar whose task has a bar with the same baseline: that bar's strip
      // stands for it, a segment of its own would take a sub-lane and shrink the bar
      if(!hasBar(data, row) && hasBaseline(data, row) && barTasks.contains(taskKey(data, row))) {
         return false;
      }

      List<Object> key;

      // the no-bar rows of a task with one baseline are one strip-only segment, whatever their
      // other fields. tagged, so the key never equals a bar's
      if(isNoBar(data, row) && hasBaseline(data, row)) {
         key = new ArrayList<>(taskCols.length + 1);
         key.add(STRIP_ONLY);
         key.addAll(taskKey(data, row));
      }
      else {
         key = new ArrayList<>(cols.length);

         for(int col : cols) {
            key.add(col < 0 ? null : data.getData(col, row));
         }
      }

      Integer first = firstRows.putIfAbsent(key, row);
      return first == null || first == row;
   }

   @Override
   public synchronized boolean isStripOnly(DataSet data, int row) {
      prepare(data);
      return isNoBar(data, row) && hasBaseline(data, row);
   }

   /**
    * The columns the rows of one bar may differ in: the milestone's own and the link columns.
    */
   Set<String> getIgnoredColumns() {
      return ignored == null ? Set.of() : ignored.get();
   }

   // find the columns once per dataset and forget the rows of an earlier one
   private void prepare(DataSet data) {
      if(lastData == null || lastData.get() != data) {
         lastData = new WeakReference<>(data);
         firstRows = new HashMap<>();
         cols = keyColumns(data);

         startCol = start == null ? -1 : data.indexOfHeader(start);
         endCol = end == null ? -1 : data.indexOfHeader(end);
         milestoneCol = milestone == null ? -1 : data.indexOfHeader(milestone);
         baselineStartCol = baselineStart == null ? -1 : data.indexOfHeader(baselineStart);
         baselineEndCol = baselineEnd == null ? -1 : data.indexOfHeader(baselineEnd);
         taskCols = taskColumns(data);
         barTasks = new HashSet<>();

         // the tasks (with their baseline) that draw a bar
         if(baselineStartCol >= 0 && baselineEndCol >= 0) {
            for(int i = 0; i < data.getRowCount(); i++) {
               if(hasBar(data, i)) {
                  barTasks.add(taskKey(data, i));
               }
            }
         }
      }
   }

   // the row draws a bar: it has a Start and an End and is not a milestone-only row
   private boolean hasBar(DataSet data, int row) {
      return startCol >= 0 && endCol >= 0 && data.getData(startCol, row) != null &&
         data.getData(endCol, row) != null && !isMilestoneOnly(data, row);
   }

   // the task (its dimension values) and its two baseline dates
   private List<Object> taskKey(DataSet data, int row) {
      List<Object> key = new ArrayList<>(taskCols.length);

      for(int col : taskCols) {
         key.add(col < 0 ? null : data.getData(col, row));
      }

      return key;
   }

   // the task dimensions and the two baseline columns, as IntervalElement keys a task
   private int[] taskColumns(DataSet data) {
      List<String> names = new ArrayList<>(dims == null ? List.of() : dims.get());
      names.add(baselineStart);
      names.add(baselineEnd);

      return names.stream()
         .mapToInt(name -> name == null ? -1 : data.indexOfHeader(name))
         .toArray();
   }

   // the row has no bar to draw: a blank End, or a milestone drawn by its diamond only
   private boolean isNoBar(DataSet data, int row) {
      return isBlankEnd(data, row) || isMilestoneOnly(data, row);
   }

   // the row has both baseline values, so it draws a strip
   private boolean hasBaseline(DataSet data, int row) {
      return baselineStartCol >= 0 && baselineEndCol >= 0 &&
         data.getData(baselineStartCol, row) != null && data.getData(baselineEndCol, row) != null;
   }

   private int[] keyColumns(DataSet data) {
      if(keys != null) {
         int[] cols = new int[keys.length];

         for(int i = 0; i < keys.length; i++) {
            cols[i] = data.indexOfHeader(keys[i]);
         }

         return cols;
      }

      // every column but the milestone's own
      Set<String> skip = ignored == null ? Set.of() : ignored.get();
      List<Integer> list = new ArrayList<>();

      for(int i = 0; i < data.getColCount(); i++) {
         if(!skip.contains(data.getHeader(i))) {
            list.add(i);
         }
      }

      return list.stream().mapToInt(Integer::intValue).toArray();
   }

   // a row with a Start but no End has no bar to draw
   private boolean isBlankEnd(DataSet data, int row) {
      return endCol >= 0 && data.getData(endCol, row) == null;
   }

   // a Start = End row with a milestone value is drawn by its diamond only
   private boolean isMilestoneOnly(DataSet data, int row) {
      if(startCol < 0 || endCol < 0 || milestoneCol < 0 ||
         data.getData(milestoneCol, row) == null)
      {
         return false;
      }

      return sameTime(data.getData(startCol, row), data.getData(endCol, row));
   }

   private static boolean sameTime(Object a, Object b) {
      if(a == null || b == null) {
         return false;
      }

      // compare instants, so a Timestamp and a Date of the same time are equal
      if(a instanceof Date d1 && b instanceof Date d2) {
         return d1.getTime() == d2.getTime();
      }

      if(a instanceof Number n1 && b instanceof Number n2) {
         return n1.doubleValue() == n2.doubleValue();
      }

      return a.equals(b);
   }

   private final String[] keys;
   private final Supplier<Set<String>> ignored;
   private final String start;
   private final String end;
   private final String milestone;
   private final String baselineStart;
   private final String baselineEnd;
   private final Supplier<List<String>> dims;
   private transient WeakReference<DataSet> lastData;
   private transient Map<List<Object>, Integer> firstRows;
   private transient int[] cols;
   private transient int[] taskCols;
   private transient Set<List<Object>> barTasks;
   private transient int startCol = -1;
   private transient int endCol = -1;
   private transient int milestoneCol = -1;
   private transient int baselineStartCol = -1;
   private transient int baselineEndCol = -1;
   // the head of the key of a strip-only segment, never a data value
   private static final Object STRIP_ONLY = new Object();
}
