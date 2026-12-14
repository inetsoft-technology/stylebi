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
package inetsoft.web.wiz.viewsheet;

import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.uql.asset.Assembly;
import inetsoft.uql.viewsheet.Viewsheet;

import java.util.Optional;

/**
 * Resets a viewsheet runtime so it shows data from its (just rewritten) base worksheet
 * (Bug #83966).
 *
 * <p>{@link RuntimeViewsheet#resetRuntime()} re-reads the base worksheet and resets the worksheet
 * sandbox, but {@code ViewsheetSandbox.resetRuntime()} keeps the per-assembly data map and the
 * chart graphs (its {@code shrink()} drops only removed assemblies), so a chart keeps returning
 * data computed from the old worksheet. Dropping the data map and graph of every assembly makes
 * the next read recompute.
 */
public final class RuntimeDataReset {
   private RuntimeDataReset() {
   }

   /**
    * Resets the runtime, then drops every assembly's cached data and chart graph.
    */
   public static void resetRuntimeAndData(RuntimeViewsheet rvs) {
      Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();
      box.ifPresent(ViewsheetSandbox::lockWrite);

      try {
         rvs.resetRuntime();
         Viewsheet vs = rvs.getViewsheet();

         if(vs != null && box.isPresent()) {
            for(Assembly assembly : vs.getAssemblies(true)) {
               String name = assembly.getAbsoluteName();
               box.get().resetDataMap(name);
               box.get().clearGraph(name);
            }
         }
      }
      finally {
         box.ifPresent(ViewsheetSandbox::unlockWrite);
      }
   }
}
