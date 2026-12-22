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

import inetsoft.report.composition.graph.calc.ValueOfCalc;
import inetsoft.uql.asset.AggregateFormula;
import inetsoft.uql.viewsheet.VSAggregateRef;
import inetsoft.uql.viewsheet.VSDataRef;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.VSUtil;

import java.util.*;
import java.util.function.UnaryOperator;

/**
 * The names a series key holds for a chart's measures. Date comparison renames a measure at
 * runtime with its calculator; a key keeps the name the measure has without it.
 */
public final class SeriesNames {
   private SeriesNames() {
   }

   /**
    * @return true for the calculator date comparison sets on a runtime measure.
    */
   public static boolean isDateComparison(Calculator calc) {
      return calc instanceof ValueOfCalc && ((ValueOfCalc) calc).getComparisonDateDims() != null;
   }

   /**
    * @return the name of a measure as a key holds it: its full name, without the calculator
    *         date comparison set.
    */
   public static String keyName(VSAggregateRef ref) {
      if(!isDateComparison(ref.getCalculator())) {
         return ref.getFullName();
      }

      String name = ref.getFullName(false);
      return ref instanceof ChartAggregateRef && ((ChartAggregateRef) ref).isDiscrete() ?
         ChartAggregateRef.DISCRETE_PREFIX + name : name;
   }

   /**
    * @return the key name of a runtime measure that date comparison renamed, else null.
    */
   public static String designName(VSDataRef ref) {
      return ref instanceof VSAggregateRef && isDateComparison(((VSAggregateRef) ref).getCalculator()) ?
         keyName((VSAggregateRef) ref) : null;
   }

   /**
    * @return the name that stays with a measure whose column or aggregate is an input or an
    *         expression, such as <tt>Sum($(Input1))</tt>: its binding as authored, without a
    *         calculator. Null for any other measure.
    */
   public static String dynamicName(VSAggregateRef ref) {
      // an XML parser reads each line break as one \n
      return dynamicName(ref, part -> part.replace("\r\n", "\n").replace('\r', '\n'));
   }

   /**
    * @param text changes the text of each part of the binding.
    */
   public static String dynamicName(VSAggregateRef ref, UnaryOperator<String> text) {
      String formula = ref.getFormulaValue();
      String column = ref.getColumnValue();
      boolean dynamic = isDynamic(formula);
      AggregateFormula aggregate = dynamic ? null : AggregateFormula.getFormula(formula);
      String second = dynamic || aggregate != null && aggregate.isTwoColumns() ?
         ref.getSecondaryColumnValue() : null;
      String n = dynamic && !"1".equals(ref.getNValue()) ||
         aggregate != null && aggregate.hasN() ? ref.getNValue() : null;

      if(column == null ||
         !dynamic && !isDynamic(column) && !isDynamic(second) && !isDynamic(n))
      {
         return null;
      }

      String name = text.apply(column);

      if(!dynamic && (aggregate == null || AggregateFormula.NONE.equals(aggregate))) {
         return name;
      }

      for(String part : new String[] { second, n }) {
         name += part == null || part.isEmpty() ? "" : ", " + text.apply(part);
      }

      return (dynamic ? text.apply(formula) : aggregate.getFormulaName()) + "(" + name + ")";
   }

   private static boolean isDynamic(String value) {
      return VSUtil.isScriptValue(value) || VSUtil.containsVariableFormula(value);
   }

   /**
    * @return the name a date comparison call gives a measure: the one that stays with it, else
    *         its key name.
    */
   public static String comparedName(VSAggregateRef ref) {
      String name = dynamicName(ref);
      return name == null ? keyName(ref) : name;
   }

   /**
    * @return the measures of the chart's binding as authored: the binding fields and the
    *         aesthetic fields, not the runtime ones.
    */
   public static List<VSAggregateRef> designAggregates(VSChartInfo info) {
      List<VSAggregateRef> refs = new ArrayList<>();

      if(info == null) {
         return refs;
      }

      for(ChartRef ref : info.getBindingRefs(false)) {
         if(ref instanceof VSChartAggregateRef) {
            refs.add((VSAggregateRef) ref);
         }
      }

      for(AestheticRef aref : info.getAestheticRefs(false)) {
         if(aref.getDataRef() instanceof VSAggregateRef) {
            refs.add((VSAggregateRef) aref.getDataRef());
         }
      }

      return refs;
   }
}
