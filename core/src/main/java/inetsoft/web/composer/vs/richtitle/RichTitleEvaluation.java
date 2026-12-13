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

/**
 * Evaluates the expressions of a chart title in the chart's scope.
 */
public final class RichTitleEvaluation {
   private RichTitleEvaluation() {
   }

   /**
    * Runs each value in the scope of the assembly, then tests the title's rules against the
    * new values and tells its series runs whether their series are in the chart. A failing
    * value keeps its old runtime value and does not stop the rest.
    * @param box the sandbox, or null to run nothing.
    * @param rt the rich title whose rules are tested, or null to only run the values.
    */
   public static void evaluate(ViewsheetSandbox box, VSAssembly assembly,
                               List<DynamicValue> values, RichTitle rt)
   {
      if(box == null || assembly == null) {
         return;
      }

      execute(box, assembly.getAbsoluteName(), values);

      if(rt != null) {
         box.matchRichTitle(assembly, rt);
         box.updateRichTitlePresence(assembly, rt);
      }
   }

   private static void execute(ViewsheetSandbox box, String name, List<DynamicValue> values) {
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
         }
      }
   }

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
