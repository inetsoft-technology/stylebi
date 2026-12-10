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
import inetsoft.graph.element.IntervalElement;

import java.util.*;

/**
 * Rolls the task rows of a Gantt data set up into one summary per group: the span of its
 * tasks, the span of their baselines, and a duration-weighted progress. Only rows that draw a
 * task bar count: Start and End both present, and not a milestone-only row (Start = End with
 * a milestone value).
 */
final class GanttSummaryRollup {
   /**
    * @param data          the data set to roll up.
    * @param start         the Start column.
    * @param end           the End column.
    * @param milestone     the milestone column, null if unbound.
    * @param progress      the progress column, null if unbound.
    * @param baselineStart the baseline start column, null if unbound.
    * @param baselineEnd   the baseline end column, null if unbound.
    */
   GanttSummaryRollup(DataSet data, String start, String end, String milestone,
                      String progress, String baselineStart, String baselineEnd)
   {
      this.data = data;
      this.start = start;
      this.end = end;
      this.milestone = milestone;
      this.progress = progress;
      this.baselineStart = baselineStart;
      this.baselineEnd = baselineEnd;
   }

   /**
    * Roll the data up by the given group dimensions, counting every row.
    *
    * @param groupDims the group columns, outermost first.
    * @return one summary per group that has a counted row, in order of first appearance.
    */
   List<Summary> rollup(List<String> groupDims) {
      return rollup(groupDims, null);
   }

   /**
    * Roll the data up by the given group dimensions. With a milestone bound, a task has a row
    * per milestone and each repeats the task's Start, End and Progress: rows equal in the
    * segment key columns are one task (one bar, as the bar element draws it) and count once.
    *
    * @param groupDims   the group columns, outermost first.
    * @param segmentKeys the columns that identify one task bar: the dimensions (all of them,
    *                    the hidden levels included), Start and End, and the baseline columns
    *                    when both are bound. Null to count every row.
    * @return one summary per group that has a counted row, in order of first appearance.
    */
   List<Summary> rollup(List<String> groupDims, List<String> segmentKeys) {
      Map<List<Object>, Acc> groups = new LinkedHashMap<>();
      int[] keyCols = segmentKeys == null ? null :
         segmentKeys.stream().mapToInt(col -> data.indexOfHeader(col)).toArray();
      Set<List<Object>> segments = new HashSet<>();

      for(int row = 0; row < data.getRowCount(); row++) {
         Object s = data.getData(start, row);
         Object e = data.getData(end, row);

         if(!isDate(s) || !isDate(e)) {
            continue;
         }

         long sm = toMillis(s);
         long em = toMillis(e);

         if(sm == em && milestone != null && data.getData(milestone, row) != null) {
            continue;
         }

         // a repeat of a task already counted (another milestone of it)
         if(keyCols != null && !segments.add(segmentKey(keyCols, row))) {
            continue;
         }

         List<Object> keys = new ArrayList<>(groupDims.size());

         for(String dim : groupDims) {
            keys.add(data.getData(dim, row));
         }

         Acc acc = groups.get(keys);

         if(acc == null) {
            acc = new Acc(keys, row);
            groups.put(keys, acc);
         }

         acc.count++;

         if(acc.start == null || sm < toMillis(acc.start)) {
            acc.start = s;
         }

         if(acc.end == null || em > toMillis(acc.end)) {
            acc.end = e;
         }

         if(baselineStart != null && baselineEnd != null) {
            Object bs = data.getData(baselineStart, row);
            Object be = data.getData(baselineEnd, row);

            if(isDate(bs) && isDate(be)) {
               if(acc.baselineStart == null || toMillis(bs) < toMillis(acc.baselineStart)) {
                  acc.baselineStart = bs;
               }

               if(acc.baselineEnd == null || toMillis(be) > toMillis(acc.baselineEnd)) {
                  acc.baselineEnd = be;
               }
            }
         }

         if(progress != null) {
            double fraction = IntervalElement.progressFraction(data.getData(progress, row));

            if(!Double.isNaN(fraction)) {
               double duration = Math.max(0, em - sm);
               acc.weighted += fraction * duration;
               acc.duration += duration;
            }
         }
      }

      List<Summary> result = new ArrayList<>(groups.size());

      for(Acc acc : groups.values()) {
         Double fraction = acc.duration > 0 ? acc.weighted / acc.duration : null;
         result.add(new Summary(acc.keys, acc.start, acc.end, acc.baselineStart,
                                acc.baselineEnd, fraction, acc.count, acc.firstRow));
      }

      return result;
   }

   // the segment key of a row; dates by their time, so a Timestamp equals a Date of its time
   private List<Object> segmentKey(int[] keyCols, int row) {
      List<Object> key = new ArrayList<>(keyCols.length);

      for(int col : keyCols) {
         Object value = col < 0 ? null : data.getData(col, row);
         key.add(value instanceof Date date ? (Object) date.getTime() : value);
      }

      return key;
   }

   /**
    * A date value in milliseconds, read as the time scale reads it: a Date by its time, a
    * Number by its value.
    */
   static long toMillis(Object date) {
      if(date instanceof Date) {
         return ((Date) date).getTime();
      }

      return ((Number) date).longValue();
   }

   private static boolean isDate(Object value) {
      return value instanceof Date || value instanceof Number;
   }

   private static final class Acc {
      Acc(List<Object> keys, int firstRow) {
         this.keys = keys;
         this.firstRow = firstRow;
      }

      final List<Object> keys;
      final int firstRow;
      int count;
      Object start, end, baselineStart, baselineEnd;
      double weighted, duration;
   }

   /**
    * The roll-up of one group.
    *
    * @param keys          the group values, in groupDims order.
    * @param start         the earliest Start of the counted rows (the original cell).
    * @param end           the latest End of the counted rows (the original cell).
    * @param baselineStart the earliest Baseline Start, null if no counted row has a baseline.
    * @param baselineEnd   the latest Baseline End, null if no counted row has a baseline.
    * @param progress      the duration-weighted progress 0..1, null for a plain bar.
    * @param taskCount     the number of counted rows (of tasks, when keyed by segment).
    * @param firstRow      the first data row of the group.
    */
   record Summary(List<Object> keys, Object start, Object end, Object baselineStart,
                  Object baselineEnd, Double progress, int taskCount, int firstRow) {
   }

   private final DataSet data;
   private final String start;
   private final String end;
   private final String milestone;
   private final String progress;
   private final String baselineStart;
   private final String baselineEnd;
}
