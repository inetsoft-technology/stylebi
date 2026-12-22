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
package inetsoft.report.script.viewsheet;

import inetsoft.report.composition.execution.DateComparisonPeriodValues;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.uql.util.TableLoadException;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.util.*;
import inetsoft.util.script.graal.ScriptFunction;
import inetsoft.util.script.graal.ScriptScope;
import inetsoft.util.script.graal.ScriptTimeoutGuard;
import inetsoft.util.swap.DataUnavailable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;
import java.util.function.Supplier;

/**
 * The two periods a chart's date comparison compares, in a script. It reads the comparison the
 * chart applies when it is called. Its functions can't be replaced, and return null when there
 * is nothing to compare.
 */
public class ChartDateComparisonScriptable implements ScriptScope {
   ChartDateComparisonScriptable(ChartVSAScriptable chart) {
      this.chart = chart;
      functions.put("label", new ScriptFunction(this, getClass(), "label"));
      functions.put("change", new ScriptFunction(this, getClass(), "change", String.class));
      functions.put("percentChange",
                    new ScriptFunction(this, getClass(), "percentChange", String.class));
   }

   /**
    * Get what the newest period is compared with, such as "vs Q2", in the language of the user.
    */
   public String label() {
      return read(this::readLabel);
   }

   private String readLabel() {
      ViewsheetSandbox box = chart.box;

      if(!(chart.getVSAssemblyInfo() instanceof ChartVSAssemblyInfo info) ||
         !DateComparisonUtil.appliedDateComparison(info))
      {
         return null;
      }

      Catalog catalog = Catalog.getCatalog(box.getUser());
      return DateComparisonLabel.getLabel(
         DateComparisonUtil.getDateComparison(info, box.getViewsheet()), catalog,
         catalog.getLocale(), new Date());
   }

   /**
    * Get the newest period's value of a measure minus the value of the period compared with.
    * @param measure the full name of the measure, or null for the first one on an axis.
    */
   public Double change(String measure) {
      return read(() -> {
         DateComparisonPeriodValues values = getValues(measure);
         return values == null ? null : values.getChange(measure);
      });
   }

   /**
    * Get the change of a measure as a fraction of the value of the period compared with.
    * @param measure the full name of the measure, or null for the first one on an axis.
    */
   public Double percentChange(String measure) {
      return read(() -> {
         DateComparisonPeriodValues values = getValues(measure);
         return values == null ? null : values.getPercentChange(measure);
      });
   }

   // a title expression that fails costs the reader the whole plot
   private <T> T read(Supplier<T> reader) {
      try {
         return reader.get();
      }
      catch(LockRestoreException | CancelledException ex) {
         throw ex;
      }
      catch(RuntimeException ex) {
         ScriptTimeoutGuard.rethrowStop(ex);
         DataUnavailable.rethrow(ex);
         TableLoadException.rethrow(ex);

         if(reported.size() < MAX_REPORTS && reported.add(ex.toString())) {
            LOG.warn("Failed to compare the periods of {}", chart.getAssembly(), ex);
         }

         return null;
      }
   }

   private DateComparisonPeriodValues getValues(String measure) {
      String name = chart.getAssembly();
      DateComparisonPeriodValues values =
         name == null ? null : chart.box.getDateComparisonPeriods(name);

      if(values != null && !values.hasMeasure(measure)) {
         report(name, measure);
         return null;
      }

      return values;
   }

   // a title runs on every refresh
   private void report(String name, String measure) {
      if(reported.size() < MAX_REPORTS && reported.add(measure)) {
         LOG.warn("{} has no measure named {} to compare", name, measure);
      }
   }

   @Override
   public Object getMember(String name) {
      return functions.get(name);
   }

   @Override
   public boolean hasMember(String name) {
      return functions.containsKey(name);
   }

   @Override
   public void putMember(String name, Object value) {
      LOG.debug("{} ignores a write to dateComparison.{}", chart.getAssembly(), name);
   }

   @Override
   public Object[] getMemberKeys() {
      return functions.keySet().toArray();
   }

   private final ChartVSAScriptable chart;
   private final Map<String, Object> functions = new LinkedHashMap<>();
   private final Set<String> reported = Collections.synchronizedSet(new HashSet<>());
   private static final int MAX_REPORTS = 100;
   private static final Logger LOG = LoggerFactory.getLogger(ChartDateComparisonScriptable.class);
}
