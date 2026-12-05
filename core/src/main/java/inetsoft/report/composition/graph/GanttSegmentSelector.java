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
      this(keys, null, start, end, milestone);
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
      this(null, ignored, start, end, milestone);
   }

   private GanttSegmentSelector(String[] keys, Supplier<Set<String>> ignored, String start,
                                String end, String milestone)
   {
      this.keys = keys;
      this.ignored = ignored;
      this.start = start;
      this.end = end;
      this.milestone = milestone;
   }

   @Override
   public synchronized boolean accept(DataSet data, int row, String[] fields) {
      if(lastData == null || lastData.get() != data) {
         lastData = new WeakReference<>(data);
         firstRows = new HashMap<>();
         cols = keyColumns(data);

         startCol = start == null ? -1 : data.indexOfHeader(start);
         endCol = end == null ? -1 : data.indexOfHeader(end);
         milestoneCol = milestone == null ? -1 : data.indexOfHeader(milestone);
      }

      if(isBlankEnd(data, row) || isMilestoneOnly(data, row)) {
         return false;
      }

      List<Object> key = new ArrayList<>(cols.length);

      for(int col : cols) {
         key.add(col < 0 ? null : data.getData(col, row));
      }

      Integer first = firstRows.putIfAbsent(key, row);
      return first == null || first == row;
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
   private transient WeakReference<DataSet> lastData;
   private transient Map<List<Object>, Integer> firstRows;
   private transient int[] cols;
   private transient int startCol = -1;
   private transient int endCol = -1;
   private transient int milestoneCol = -1;
}
