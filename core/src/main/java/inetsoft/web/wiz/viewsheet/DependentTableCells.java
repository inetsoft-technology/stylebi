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

import inetsoft.analytic.composition.event.VSEventUtil;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.uql.asset.Assembly;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.erm.DataRefWrapper;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.VSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VSUtil;
import inetsoft.web.viewsheet.command.LoadTableDataCommand;
import inetsoft.web.viewsheet.controller.table.BaseTableService;
import inetsoft.web.viewsheet.service.CommandDispatcher;
import inetsoft.web.wiz.dispatch.CapturingCommandDispatcher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.security.Principal;
import java.util.*;

/**
 * Produces the cells of the tables a write changed without being the written assembly (Bug #82590).
 *
 * <p>An aggregate calc field ({@code baseOnDetail=false}, e.g. {@code field['Sum(Price)'] / 2})
 * is computed from the aggregates bound anywhere in the viewsheet on its source table, and that
 * link is by table, not by assembly. Binding an aggregate on assembly B therefore changes the
 * result of assembly A that shows the calc field, but the native binding edit only dispatches a
 * {@code LoadTableDataCommand} for B. A table's cells reach the browser only as that command, so
 * the paired Composer kept painting A empty until the user pressed Refresh.
 *
 * <p>{@link #produce} loads those tables after the mutation and appends the commands to the list
 * the capture forwarder sends to the browser. It follows
 * {@code CalcTableService#produceCellsForCanvas} (Bug #80844): a throw-away capturing dispatcher,
 * only the {@code LoadTableDataCommand} moved, failures logged and never thrown.
 */
final class DependentTableCells {
   private DependentTableCells() {
   }

   /**
    * Names of the visible tables that show an aggregate calc field and whose cells the mutation
    * did not already produce, i.e. the ones whose browser copy may now be stale.
    *
    * @param alreadyLoaded the assemblies the mutation dispatched a table load for
    */
   static List<String> dependents(RuntimeViewsheet rvs, Viewsheet vs, Set<String> alreadyLoaded) {
      List<String> names = new ArrayList<>();

      if(vs == null) {
         return names;
      }

      for(Assembly assembly : vs.getAssemblies(true)) {
         if(!(assembly instanceof TableDataVSAssembly table) ||
            alreadyLoaded.contains(table.getAbsoluteName()) || !showsAggregateCalc(table))
         {
            continue;
         }

         if(isVisible(rvs, table)) {
            names.add(table.getAbsoluteName());
         }
      }

      return names;
   }

   /**
    * Loads the {@link #dependents} of the mutation and appends their table data commands to
    * {@code produced}. Best effort: a failure here never fails or alters the user's write.
    */
   static void produce(RuntimeViewsheet rvs, Principal user,
                       List<CommandDispatcher.Command> produced)
   {
      try {
         Set<String> loaded = new HashSet<>();

         for(CommandDispatcher.Command c : produced) {
            if(c.getCommand() instanceof LoadTableDataCommand && c.getAssembly() != null) {
               loaded.add(c.getAssembly());
            }
         }

         Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();

         if(box.isEmpty()) {
            return;
         }

         for(String name : dependents(rvs, rvs.getViewsheet(), loaded)) {
            load(rvs, box.get(), user, name, produced);
         }
      }
      catch(Exception e) {
         LOG.warn("Could not produce the cells of the tables depending on an aggregate calc field",
                  e);
      }
   }

   private static void load(RuntimeViewsheet rvs, ViewsheetSandbox box, Principal user,
                            String name, List<CommandDispatcher.Command> produced)
   {
      Assembly assembly = rvs.getViewsheet().getAssembly(name);
      int start = assembly instanceof TableDataVSAssembly table ? table.getLastStartRow() : 0;
      List<CommandDispatcher.Command> loads = new ArrayList<>();

      try {
         // a worksheet-source viewsheet does not expire a cached table when the aggregates bound
         // elsewhere change, so the cached lens is dropped and rebuilt, as the native refresh does
         box.resetDataMap(name);

         CapturingCommandDispatcher.withCapturingDispatcher(user, scratch -> {
            try {
               BaseTableService.loadTableData(rvs, name, 0, start, 100, null, scratch, true);
            }
            finally {
               for(CommandDispatcher.Command c : scratch.getCapturedCommands()) {
                  if(c.getCommand() instanceof LoadTableDataCommand) {
                     loads.add(c);
                  }
               }
            }

            return null;
         });
      }
      catch(Exception e) {
         LOG.debug("Cell data for {} not produced for the canvas: {}", name, e.getMessage());
      }

      produced.addAll(loads);
   }

   private static boolean isVisible(RuntimeViewsheet rvs, TableDataVSAssembly table) {
      VSAssemblyInfo info = table.getVSAssemblyInfo();
      String name = table.getAbsoluteName();

      return VSEventUtil.isVisible(rvs, table) || info.isControlByScript() ||
         rvs.isRuntime() && (rvs.isTipView(name) || rvs.isPopComponent(name));
   }

   private static boolean showsAggregateCalc(TableDataVSAssembly table) {
      if(!(table instanceof BindableVSAssembly bindable)) {
         return false;
      }

      DataRef[] refs = bindable.getBindingRefs();

      if(refs == null) {
         return false;
      }

      for(DataRef ref : refs) {
         while(ref instanceof DataRefWrapper wrapper && !VSUtil.isAggregateCalc(ref)) {
            ref = wrapper.getDataRef();
         }

         if(VSUtil.isAggregateCalc(ref)) {
            return true;
         }
      }

      return false;
   }

   private static final Logger LOG = LoggerFactory.getLogger(DependentTableCells.class);
}
