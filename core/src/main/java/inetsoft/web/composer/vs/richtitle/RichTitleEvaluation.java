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
package inetsoft.web.composer.vs.richtitle;

import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.uql.viewsheet.DynamicValue;
import inetsoft.uql.viewsheet.VSAssembly;
import inetsoft.uql.viewsheet.VSCompositeFormat;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Evaluates the expressions of a chart title in the chart's scope.
 */
public final class RichTitleEvaluation {
   private RichTitleEvaluation() {
   }

   /**
    * Runs each value in the scope of the assembly, then tests the title's rules against the
    * new values and tells its series runs whether their series are in the chart. A failing
    * value does not stop the rest; it keeps its old runtime value, unless it belongs to the
    * chart's stored rich title, which the sandbox clears.
    * @param box the sandbox, or null to run nothing.
    * @param rt the rich title whose rules are tested, or null to only run the values.
    */
   public static void evaluate(ViewsheetSandbox box, VSAssembly assembly,
                               List<DynamicValue> values, RichTitle rt)
   {
      evaluate(box, assembly, values, rt, null);
   }

   /**
    * Runs the values as {@link #evaluate(ViewsheetSandbox, VSAssembly, List, RichTitle)}.
    * @param failures receives the message of each failing value by identity, "" for none; null
    *                 to not collect them.
    */
   public static void evaluate(ViewsheetSandbox box, VSAssembly assembly,
                               List<DynamicValue> values, RichTitle rt,
                               Map<DynamicValue, String> failures)
   {
      if(box == null || assembly == null) {
         return;
      }

      execute(box, assembly.getAbsoluteName(), values, failures);

      if(rt != null) {
         box.matchRichTitle(assembly, rt);
         box.updateRichTitlePresence(assembly, rt);
      }
   }

   private static void execute(ViewsheetSandbox box, String name, List<DynamicValue> values,
                               Map<DynamicValue, String> failures)
   {
      if(name == null || values == null) {
         return;
      }

      for(DynamicValue value : values) {
         if(value == null) {
            continue;
         }

         try {
            box.executeDynamicValues(name, Collections.singletonList(value));
         }
         catch(Exception ex) {
            LOG.debug("Failed to evaluate a title expression of {}", name, ex);

            if(failures != null) {
               String message = scriptMessage(ex);
               failures.put(value, message == null ? "" : message);
            }
         }
      }
   }

   /**
    * @return the failure as the author should read it: the first line of the script's own
    *         message, cut at 200 characters, then the engine's "To fix" line; null for none.
    */
   public static String scriptMessage(Throwable ex) {
      Throwable wrapper = ex;

      for(Throwable t = ex; t != null; t = t.getCause() == t ? null : t.getCause()) {
         if(t.getMessage() != null && t.getMessage().startsWith(WRAPPER)) {
            wrapper = t;
            break;
         }
      }

      boolean wrapped = wrapper.getMessage() != null && wrapper.getMessage().startsWith(WRAPPER);
      String text = wrapped && wrapper.getCause() != null ? wrapper.getCause().getMessage() :
         wrapper.getMessage();
      String first = firstLine(text);

      if(first == null) {
         return null;
      }

      if(first.length() > 200) {
         first = first.substring(0, 200) + "…";
      }

      String fix = null;

      if(wrapper.getMessage() != null) {
         for(String line : wrapper.getMessage().split("\\R")) {
            if(line.startsWith("To fix: ")) {
               fix = line.trim();
               break;
            }
         }
      }

      return fix == null ? first : first + " " + fix;
   }

   private static String firstLine(String text) {
      if(text == null) {
         return null;
      }

      for(String line : text.split("\\R")) {
         if(!line.isBlank()) {
            return line.trim();
         }
      }

      return null;
   }

   private static final String WRAPPER = "Script execution error";

   /**
    * @return the plain title a rich title converts to: a single text run as written, else the
    *         evaluated text of its cells flattened.
    */
   public static String plainValue(ViewsheetSandbox box, VSAssembly assembly, RichTitle rich,
                                   VSCompositeFormat titleFormat)
   {
      List<TitleRun> runs = rich.getRuns();

      if(runs.size() != 1 || !RichTitleText.isPlainText(runs.get(0))) {
         evaluate(box, assembly, rich.getDynamicValues(), rich);
      }

      return RichTitleText.plainValue(rich, titleFormat);
   }

   private static final Logger LOG = LoggerFactory.getLogger(RichTitleEvaluation.class);
}
