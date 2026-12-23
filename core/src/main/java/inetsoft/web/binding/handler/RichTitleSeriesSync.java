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
package inetsoft.web.binding.handler;

import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.graph.SeriesNames;
import inetsoft.uql.viewsheet.VSAggregateRef;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.DateComparisonExpressions;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.web.vswizard.model.VSWizardOriginalModel;
import inetsoft.web.vswizard.model.recommender.VSTemporaryInfo;

import java.util.*;
import java.util.function.Function;

/**
 * Keeps the colour-bound words and the date comparison calls of a chart's rich title on their
 * series when the author changes a measure's formula or calculation. A measure's series is named
 * by its full name, which such a change renames.
 */
public final class RichTitleSeriesSync {
   private RichTitleSeriesSync() {
   }

   /**
    * Move the series keys and the compared measures of the new info's title from the measures the
    * change removed to the measures it added. Only a column with exactly one removed and one
    * added measure is paired.
    * It is called with the info the chart has now and the info it is about to get.
    */
   public static void sync(ChartVSAssemblyInfo oldInfo, ChartVSAssemblyInfo newInfo) {
      sync(oldInfo, newInfo, newInfo == null ? null : newInfo.getName());
   }

   /**
    * As {@link #sync(ChartVSAssemblyInfo, ChartVSAssemblyInfo)}, for a chart of a runtime sheet,
    * which may be the wizard's temporary copy of another one.
    */
   public static void sync(RuntimeViewsheet rvs, ChartVSAssemblyInfo oldInfo,
                           ChartVSAssemblyInfo newInfo)
   {
      VSTemporaryInfo wizard = newInfo.isWizardTemporary() ? rvs.getVSTemporaryInfo() : null;
      VSWizardOriginalModel original = wizard == null ? null : wizard.getOriginalModel();
      String name = original == null ? null : original.getOriginalName();
      sync(oldInfo, newInfo, name == null ? newInfo.getName() : name);
   }

   /**
    * As {@link #sync(ChartVSAssemblyInfo, ChartVSAssemblyInfo)}, for a new info under another name.
    * @param chart the name the title's date comparison calls know the chart by.
    */
   public static void sync(ChartVSAssemblyInfo oldInfo, ChartVSAssemblyInfo newInfo,
                           String chart)
   {
      RichTitle title = newInfo == null ? null : newInfo.getRichTitle();

      if(oldInfo == null || title == null ||
         !title.hasSeries() && !DateComparisonExpressions.uses(title))
      {
         return;
      }

      Map<String, String> renames = renames(oldInfo, newInfo, SeriesNames::keyName);

      for(TitleRun run : title.getRuns()) {
         SeriesKey key = run.getSeries();
         String name = key == null ? null : renames.get(key.getAggregate());

         if(name != null) {
            run.setForeground(RunColor.series(withAggregate(key, name)));
         }
      }

      renames.putAll(renames(oldInfo, newInfo, SeriesNames::comparedName));
      DateComparisonExpressions.renameMeasures(title, chart, renames);
   }

   // the names of the measures the change removed to those of the ones that took their place
   private static Map<String, String> renames(ChartVSAssemblyInfo oldInfo,
                                              ChartVSAssemblyInfo newInfo,
                                              Function<VSAggregateRef, String> naming)
   {
      Map<String, String> columns = new LinkedHashMap<>();
      Map<String, String> oldNames = names(oldInfo, columns, naming);
      Map<String, String> newNames = names(newInfo, columns, naming);
      Map<String, String> renames = new HashMap<>();

      for(String column : new LinkedHashSet<>(columns.values())) {
         List<String> gone = missing(oldNames, newNames, column);
         List<String> added = missing(newNames, oldNames, column);

         if(gone.size() == 1 && added.size() == 1) {
            renames.put(gone.get(0), added.get(0));
         }
      }

      return renames;
   }

   /**
    * @return the key with another measure.
    */
   static SeriesKey withAggregate(SeriesKey key, String aggregate) {
      return key.isMeasure() ? SeriesKey.measure(aggregate) :
         SeriesKey.value(aggregate, key.getField(), key.getValue());
   }

   // the names of the aggregates of an info to their columns, also noted in all
   private static Map<String, String> names(ChartVSAssemblyInfo info, Map<String, String> all,
                                            Function<VSAggregateRef, String> naming)
   {
      Map<String, String> names = new LinkedHashMap<>();
      // as authored: the runtime refs carry what date comparison made of them
      for(VSAggregateRef ref : SeriesNames.designAggregates(info.getVSChartInfo())) {
         if(ref.getColumnValue() == null) {
            continue;
         }

         String column = SeriesNames.savedText(ref.getColumnValue());
         names.put(naming.apply(ref), column);
         all.put(naming.apply(ref), column);
      }

      return names;
   }

   // the names of the column in the first map and not in the second
   private static List<String> missing(Map<String, String> from, Map<String, String> other,
                                       String column)
   {
      List<String> list = new ArrayList<>();

      for(Map.Entry<String, String> entry : from.entrySet()) {
         if(column.equals(entry.getValue()) && !other.containsKey(entry.getKey())) {
            list.add(entry.getKey());
         }
      }

      return list;
   }
}
