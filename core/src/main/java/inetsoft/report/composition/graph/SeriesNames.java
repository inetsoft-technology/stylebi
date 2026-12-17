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
import inetsoft.uql.viewsheet.VSAggregateRef;
import inetsoft.uql.viewsheet.VSDataRef;
import inetsoft.uql.viewsheet.graph.*;

import java.util.*;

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
