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
package inetsoft.uql.viewsheet.internal;

import inetsoft.report.filter.ConditionGroup;
import inetsoft.uql.Condition;
import inetsoft.uql.ConditionItem;
import inetsoft.uql.ConditionList;
import inetsoft.uql.XCondition;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.*;

import java.util.*;

/**
 * This class stores the range condition values.
 *
 * @version 9.1
 * @author InetSoft Technology Corp
 */
public class RangeCondition {
   /**
    * Create range conditions from normal conditions in the form of greater
    * than and less than.
    */
   public static List<Object> createRangeConditions(ConditionList conds, String id) {
      Vector<Object> list = new Vector<>();

      for(int i = 0; i < conds.getSize() + 1; i += 4) {
         ConditionItem greater = conds.getConditionItem(i);
         ConditionItem less = conds.getConditionItem(i + 2);
         final boolean lowerInclusive = greater.getCondition().isEqual();
         final boolean upperInclusive = less.getCondition().isEqual();

         RangeCondition cond = new RangeCondition(
            new Object[] {greater.getCondition().getValue(0)},
            new Object[] {less.getCondition().getValue(0)},
            new DataRef[] {greater.getAttribute()},
            lowerInclusive, upperInclusive, false, id);
         list.add(cond);
      }

      return list;
   }

   public static RangeCondition from(TimeSliderVSAssembly assembly) {
      return from(assembly, assembly.getDataRefs());
   }

   public static RangeCondition from(TimeSliderVSAssembly assembly, DataRef[] refs) {
      final Object[] mins = assembly.getSplitSelectedMinValues();
      Object[] nmins = getFixedDateValues(mins, refs);

      final Object[] maxes = assembly.getSplitSelectedMaxValues();
      Object[] nmaxes = getFixedDateValues(maxes, refs);

      final TimeInfo tinfo = assembly.getTimeInfo();
      // splitSelectedMax already accounts for upper inclusivity for composite time sliders
      boolean upperInclusive =
         assembly.isUpperInclusive() || tinfo instanceof CompositeTimeInfo;
      final boolean lowerInclusive = true;

      // An inclusive upper bound ends at the last millisecond of its unit (e.g. 23:59:59.999).
      // Truncated to a date it becomes midnight, which drops the rows of that day that have a
      // time of day when the condition is pushed to SQL. Use the half-open bound (col < next
      // day) instead; it selects the whole day on both the SQL and in-memory paths.
      if(upperInclusive && !(tinfo instanceof CompositeTimeInfo) && refs != null &&
         nmaxes.length == 1 && refs.length == 1 && isDateType(refs[0]) &&
         maxes[0] instanceof java.util.Date && hasTimeOfDay((java.util.Date) maxes[0]))
      {
         final Calendar calendar = Calendar.getInstance();
         calendar.setTime((java.util.Date) maxes[0]);
         calendar.set(Calendar.HOUR_OF_DAY, 0);
         calendar.set(Calendar.MINUTE, 0);
         calendar.set(Calendar.SECOND, 0);
         calendar.set(Calendar.MILLISECOND, 0);
         calendar.add(Calendar.DATE, 1);
         nmaxes = new Object[] { new java.sql.Date(calendar.getTimeInMillis()) };
         upperInclusive = false;
      }
      final boolean nullable = tinfo instanceof CompositeTimeInfo;

      return new RangeCondition(nmins, nmaxes, refs, lowerInclusive, upperInclusive, nullable,
                                assembly.getName());
   }

   private static boolean isDateType(DataRef ref) {
      return XSchema.DATE.equals(ref.getDataType());
   }

   private static boolean hasTimeOfDay(java.util.Date date) {
      final Calendar calendar = Calendar.getInstance();
      calendar.setTime(date);
      return calendar.get(Calendar.HOUR_OF_DAY) != 0 || calendar.get(Calendar.MINUTE) != 0 ||
         calendar.get(Calendar.SECOND) != 0 || calendar.get(Calendar.MILLISECOND) != 0;
   }

   private static Object[] getFixedDateValues(Object[] values, DataRef[] refs) {
      Object[] nvalues = new Object[values.length];

      for(int i = 0; i < values.length; i++) {
         if(refs != null && XSchema.DATE.equals(refs[i].getDataType()) &&
            values[i] instanceof java.util.Date)
         {
            nvalues[i] = new java.sql.Date(((java.util.Date) values[i]).getTime());
         }
         else {
            nvalues[i] = values[i];
         }
      }

      return nvalues;
   }

   private RangeCondition(Object[] mins, Object[] maxes, DataRef[] refs, boolean lowerInclusive,
                         boolean upperInclusive, boolean nullable, String id)
   {
      if(mins.length != maxes.length || mins.length != refs.length) {
         throw new IllegalArgumentException(
            "Range Condition constructor args must have same length");
      }

      this.mins = mins;
      this.maxes = maxes;
      this.refs = refs;
      this.lowerInclusive = lowerInclusive;
      this.upperInclusive = upperInclusive;
      this.nullable = nullable;
      this.id = id;
   }

   public boolean evaluate(Object[] vals) {
      return getEvaluator().evaluate(vals);
   }

   private ConditionGroup getEvaluator() {
      if(evaluator == null) {
         final Map<String, Integer> columnIndices = new HashMap<>();

         for(int i = 0; i < refs.length; i++) {
            columnIndices.put(refs[i].toView(), i);
         }

         final ConditionList conditionList = createConditionList();
         evaluator = new ConditionGroup(conditionList, columnIndices);
      }

      return evaluator;
   }

   /**
    * Create a condition list for the range.
    */
   public ConditionList createConditionList() {
      if(conditionList == null) {
         conditionList = new RangeConditionListCreator(this).createConditionList();
      }

      return conditionList;
   }

   /**
    * Create the condition list of the range for evaluation against the values of a
    * materialized view (Bug #83086). The string range of a composite range slider has to
    * be compared with the comparator that sorts the ticks of the slider, so its conditions
    * are marked as memory-only (see ViewsheetSandbox.markMemoryOnly). Other ranges are
    * returned as is.
    */
   public ConditionList createMemoryOrderConditionList() {
      ConditionList conds = createConditionList();

      if(!nullable || conds == null || refs == null ||
         Arrays.stream(refs).noneMatch(
            ref -> ref != null && XSchema.STRING.equals(ref.getDataType())))
      {
         return conds;
      }

      // the cached list is shared with the evaluator, mark a copy
      conds = conds.clone();

      for(int i = 0; i < conds.getSize(); i += 2) {
         XCondition xcond = conds.getConditionItem(i).getXCondition();

         if(xcond instanceof Condition) {
            ((Condition) xcond).setMemoryOnly(true);
         }
      }

      return conds;
   }

   public Object[] getMins() {
      return mins;
   }

   public Object[] getMaxes() {
      return maxes;
   }

   public DataRef[] getRefs() {
      return refs;
   }

   public boolean isUpperInclusive() {
      return upperInclusive;
   }

   public boolean isLowerInclusive() {
      return lowerInclusive;
   }

   boolean isNullable() {
      return nullable;
   }

   /**
    * Conditions below to the same group (e.g. one calendar) share the same id.
    */
   public String getId() {
      return id;
   }

   public String toString() {
      final String lowerBracket = lowerInclusive ? "[" : "(";
      final String upperBracket = upperInclusive ? "]" : ")";

      final StringJoiner joiner = new StringJoiner(" - ", lowerBracket, upperBracket);
      joiner.add(Arrays.toString(mins));
      joiner.add(Arrays.toString(maxes));

      return "RangeCondition" + joiner;
   }

   private ConditionList conditionList;
   private ConditionGroup evaluator;

   private final Object[] mins;
   private final Object[] maxes;
   private final DataRef[] refs;
   private final boolean lowerInclusive;
   private final boolean upperInclusive;
   private final boolean nullable;
   private final String id;
}
