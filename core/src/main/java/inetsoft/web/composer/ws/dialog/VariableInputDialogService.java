/*
 * This file is part of StyleBI.
 * Copyright (C) 2025  InetSoft Technology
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

package inetsoft.web.composer.ws.dialog;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.cluster.*;
import inetsoft.report.composition.*;
import inetsoft.report.composition.event.AssetEventUtil;
import inetsoft.report.composition.execution.AssetQuerySandbox;
import inetsoft.sree.SreeEnv;
import inetsoft.uql.ColumnSelection;
import inetsoft.uql.VariableTable;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.WSExecution;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.schema.UserVariable;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.util.Catalog;
import inetsoft.util.CoreTool;
import inetsoft.web.composer.ws.WorksheetControllerService;
import inetsoft.web.composer.ws.assembly.VariableAssemblyModelInfo;
import inetsoft.web.composer.ws.assembly.WorksheetEventUtil;
import inetsoft.web.composer.ws.command.WSCollectVariablesCommand;
import inetsoft.web.composer.ws.event.WSCollectVariablesOverEvent;
import inetsoft.web.viewsheet.command.MessageCommand;
import inetsoft.web.viewsheet.service.CommandDispatcher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import java.security.Principal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.LongSupplier;

@Service
@ClusterProxy
public class VariableInputDialogService extends WorksheetControllerService {

   public VariableInputDialogService(ViewsheetService viewsheetService, DataSourceRegistry dataSourceRegistry)
   {
      super(viewsheetService, dataSourceRegistry);
   }

   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public List<VariableAssemblyModelInfo> getModel(@ClusterProxyKey String runtimeId,
                                                   Principal principal) throws Exception
   {
         final WorksheetService engine = getWorksheetEngine();
      RuntimeWorksheet rws = engine.getWorksheet(runtimeId, principal);
      WSCollectVariablesCommand res = WorksheetEventUtil.refreshVariables(rws, engine, true);

      return res == null ? new ArrayList<>() : res.varInfos();
   }

   @ClusterWriteMethod
   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public Void restoreVariable(@ClusterProxyKey String runtimeId, Principal principal) throws Exception {
      RuntimeWorksheet rws = getRuntimeWorksheet(runtimeId, principal);
      AssetQuerySandbox box = rws.getAssetQuerySandbox();

      box.restoreVariables();

      return null;
   }

   @ClusterWriteMethod
   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public Void initVariableInfos(@ClusterProxyKey String runtimeId, WSCollectVariablesOverEvent event, Principal principal,
      CommandDispatcher commandDispatcher) throws Exception
   {
      RuntimeWorksheet rws = getRuntimeWorksheet(runtimeId, principal);
      AssetQuerySandbox box = rws.getAssetQuerySandbox();
      String wsName = rws.getEntry().getSheetName();
      Worksheet ws = rws.getWorksheet();
      VariableTable vtable = new VariableTable();
      Assembly[] assemblies = ws.getAssemblies();
      Principal user = rws.getUser();
      final WorksheetService engine = getWorksheetEngine();

      if(event.values() != null) {
         for(int i = 0; i < event.values().length; i++) {
            if(event.values()[i] == null) {
               continue;
            }

            Object[] values = new Object[event.values()[i].length];

            for(int k = 0; k < values.length; k++) {
               String tempVal = event.values()[i][k];
               values[k] = tempVal == null ? null : CoreTool.getData(event.types()[i], tempVal, true);
            }

            String vname = event.names()[i];
            boolean userSelected = event.userSelected()[i];
            boolean usedInOneOf = event.usedInOneOf()[i];
            // VariableInputDialog already call splitValue() for oneOf, which handles quoted
            // strings. so just use the value (array) as is. otherwise a quote string containing
            // comma will be split again in Tool.convertParameter(). (64030)
            Object varValue = values.length == 1 ? values[0] : values;
            vtable.setAsIs(vname, usedInOneOf && values.getClass().isArray());
            vtable.put(vname, varValue);

            if(varValue == null && userSelected) {
               vtable.setNotIgnoredNull(vname);
            }

            // fix bug1302156734351, should keep the values as a Array.
            // vtable.put(vname, values);
            engine.setCachedProperty(user, wsName + " variable : " + vname, varValue);
         }

         box.refreshVariableTable(vtable);
      }

      box.reset();
      Set<String> deferred = new LinkedHashSet<>();

      for(Assembly assembly : assemblies) {
         AssetEventUtil.refreshTableLastModified(ws, assembly.getName(), true);

         // Opening a worksheet shows the saved columns of the tables (their metadata) as they
         // are and does not query the data sources: running the query of every table one after
         // another took minutes when a source was slow or failing, with a blank worksheet until
         // the last one was done. A table without saved columns still loads them here. The
         // saved columns of the other tables are checked against the source right after the
         // worksheet is shown, see refreshSavedColumns.
         if(assembly instanceof TabularTableAssembly) {
            loadOrDefer((TabularTableAssembly) assembly, event.initial(),
                        table -> refreshTabularColumnSelection(table, box), deferred);
         }

         WorksheetEventUtil.loadTableData(rws, assembly.getName(), false, false);

         if(event.refreshColumns()) {
            WorksheetEventUtil.refreshColumnSelection(rws, assembly.getName(), true,
                                                      commandDispatcher);
         }

         if(!event.initial()) {
            WorksheetEventUtil.refreshAssembly(
               rws, assembly.getName(), false, commandDispatcher, principal);
         }
      }

      WorksheetEventUtil.layout(rws, commandDispatcher);
      WorksheetEventUtil.refreshDateRange(ws);

      if(event.initial()) {
         // the tables to check after the worksheet is shown; the ones loaded above are current
         storePending(rws, deferred);
         WorksheetEventUtil.refreshWorksheet(
            rws, engine, false, false, commandDispatcher, principal);
      }

      return null;
   }

   /**
    * Whether the load of the columns of a table is left until after the worksheet is shown. That
    * is only done when a worksheet is first opened and the table already has saved columns.
    */
   static boolean isColumnRefreshDeferred(TabularTableAssembly assembly, boolean initial) {
      if(!initial || assembly.getAllVariables().length == 0) {
         return false;
      }

      ColumnSelection columns = assembly.getColumnSelection();
      return columns != null && !columns.isEmpty();
   }

   /**
    * Load the columns of a table now, or record it in <tt>deferred</tt> to be checked after the
    * worksheet is shown (see {@link #isColumnRefreshDeferred}).
    */
   static void loadOrDefer(TabularTableAssembly assembly, boolean initial, ColumnLoader loader,
                           Set<String> deferred) throws Exception
   {
      if(isColumnRefreshDeferred(assembly, initial)) {
         deferred.add(assembly.getName());
      }
      else {
         loader.load(assembly);
      }
   }

   /**
    * The name, data type and alias of each column of a table, used to tell whether the columns
    * changed.
    */
   static List<String> columnSignature(TabularTableAssembly assembly) {
      List<String> signature = new ArrayList<>();
      ColumnSelection columns = assembly.getColumnSelection();

      for(int i = 0; columns != null && i < columns.getAttributeCount(); i++) {
         DataRef ref = columns.getAttribute(i);
         String type = ref.getDataType();
         String alias = ref instanceof ColumnRef ? ((ColumnRef) ref).getAlias() : null;
         signature.add(ref.getName() + "|" + type + "|" + (alias == null ? "" : alias));
      }

      return signature;
   }

   /**
    * Load the columns of the given tables, one after another, until the time limit.
    * @param changed receives the tables whose columns changed.
    * @return the names of the tables that were not checked because of the time limit.
    */
   static List<String> checkSavedColumns(List<TabularTableAssembly> tables, ColumnLoader loader,
                                         LongSupplier clock, long limit,
                                         List<TabularTableAssembly> changed)
   {
      long deadline = clock.getAsLong() + limit;
      List<String> unchecked = new ArrayList<>();

      for(TabularTableAssembly table : tables) {
         if(!unchecked.isEmpty() || clock.getAsLong() > deadline) {
            unchecked.add(table.getName());
            continue;
         }

         List<String> before = columnSignature(table);

         try {
            loader.load(table);
         }
         catch(Exception ex) {
            LOG.warn("Failed to load the columns of '{}', the saved columns are used",
                     table.getName(), ex);
            continue;
         }

         if(!before.equals(columnSignature(table))) {
            changed.add(table);
         }
      }

      if(!unchecked.isEmpty()) {
         LOG.warn("Stopped checking the columns of the tables after {} ms, the saved columns " +
                  "of {} are used as they are", limit, unchecked);
      }

      return unchecked;
   }

   @FunctionalInterface
   interface ColumnLoader {
      void load(TabularTableAssembly assembly) throws Exception;
   }

   /**
    * Keep the names of the tables to check on the runtime worksheet. The prop map of a sheet is
    * serialized with a class allowlist, so the names are kept as one String.
    */
   static void storePending(RuntimeSheet rws, Set<String> names) {
      rws.setProperty(PENDING_COLUMN_CHECK, encodePending(names));
   }

   /**
    * Get the names stored by {@link #storePending} and clear them, so a check runs once.
    */
   static Set<String> takePending(RuntimeSheet rws) {
      Set<String> names = decodePending(rws.getProperty(PENDING_COLUMN_CHECK));
      rws.setProperty(PENDING_COLUMN_CHECK, null);
      return names;
   }

   static String encodePending(Set<String> names) {
      return String.join(PENDING_SEPARATOR, names);
   }

   static Set<String> decodePending(Object value) {
      Set<String> names = new LinkedHashSet<>();

      if(value instanceof String && !((String) value).isEmpty()) {
         names.addAll(Arrays.asList(((String) value).split(PENDING_SEPARATOR)));
      }

      return names;
   }

   static List<TabularTableAssembly> pendingTables(Assembly[] assemblies, Set<String> pending) {
      List<TabularTableAssembly> tables = new ArrayList<>();

      for(Assembly assembly : assemblies) {
         if(assembly instanceof TabularTableAssembly && pending.contains(assembly.getName())) {
            tables.add((TabularTableAssembly) assembly);
         }
      }

      return tables;
   }

   @FunctionalInterface
   interface TableRefresher {
      void refresh(TabularTableAssembly assembly, boolean recursive) throws Exception;
   }

   /**
    * @param unchecked the names of the tables left unchecked by the time limit.
    * @param changed the number of tables whose columns changed.
    */
   record CheckResult(List<String> unchecked, int changed) {
   }

   /**
    * Load the columns of the tables up to the time limit, and refresh each table whose columns
    * changed together with the tables that depend on it. A table that fails to refresh is
    * logged and does not stop the others.
    */
   static CheckResult runColumnCheck(List<TabularTableAssembly> tables, ColumnLoader loader,
                                     TableRefresher refresher, LongSupplier clock, long limit)
   {
      List<TabularTableAssembly> changed = new ArrayList<>();
      List<String> unchecked = checkSavedColumns(tables, loader, clock, limit, changed);

      for(TabularTableAssembly table : changed) {
         try {
            refresher.refresh(table, true);
         }
         catch(Exception ex) {
            LOG.warn("Failed to refresh '{}' and its dependents after its columns changed",
                     table.getName(), ex);
         }
      }

      return new CheckResult(unchecked, changed.size());
   }

   /**
    * Check the saved columns of the tables whose load was left out when the worksheet was
    * opened (the tables the open event loaded are not queried again), and update a table whose
    * columns changed, with the tables that depend on it. It runs after the worksheet is shown,
    * so a slow or failing source does not hold up opening it. A table that fails keeps its saved
    * columns, and the user is told when the time limit left tables unchecked. Edits to the
    * worksheet wait for the check to finish.
    */
   @ClusterWriteMethod
   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public Void refreshSavedColumns(@ClusterProxyKey String runtimeId, Principal principal,
                                   CommandDispatcher commandDispatcher) throws Exception
   {
      RuntimeWorksheet rws = getRuntimeWorksheet(runtimeId, principal);
      AssetQuerySandbox box = rws.getAssetQuerySandbox();
      Set<String> pending = takePending(rws);

      if(pending.isEmpty()) {
         return null;
      }

      long limit = getCheckTimeLimit();
      CheckResult result = runColumnCheck(
         pendingTables(rws.getWorksheet().getAssemblies(), pending),
         table -> refreshTabularColumnSelection(table, box),
         (table, recursive) -> {
            WorksheetEventUtil.refreshColumnSelection(
               rws, table.getName(), true, commandDispatcher);
            WorksheetEventUtil.refreshAssembly(
               rws, table.getName(), recursive, commandDispatcher, principal);
         },
         System::currentTimeMillis, limit);

      if(result.changed() > 0) {
         WorksheetEventUtil.layout(rws, commandDispatcher);
      }

      if(!result.unchecked().isEmpty()) {
         MessageCommand message = new MessageCommand();
         message.setMessage(Catalog.getCatalog().getString(
            "common.worksheet.columnsNotChecked", String.valueOf(result.unchecked().size()),
            String.valueOf(limit / 1000)));
         message.setType(MessageCommand.Type.INFO);
         commandDispatcher.sendCommand(message);
      }

      return null;
   }

   private static long getCheckTimeLimit() {
      try {
         long limit = Long.parseLong(SreeEnv.getProperty(CHECK_TIME_LIMIT_PROPERTY, "60000"));
         return Math.max(0L, Math.min(limit, MAX_CHECK_TIME_LIMIT));
      }
      catch(NumberFormatException ex) {
         return 60000L;
      }
   }

   private void refreshTabularColumnSelection(TabularTableAssembly assembly,
                                              AssetQuerySandbox box) throws Exception
   {
      final UserVariable[] variables = assembly.getAllVariables();

      if(variables.length > 0) {
         WSExecution.setAssetQuerySandbox(box);

         try {
            assembly.loadColumnSelection(box.getVariableTable(), false, box.getQueryManager());
         }
         finally {
            WSExecution.setAssetQuerySandbox(null);
         }
      }
   }

   private static final String PENDING_COLUMN_CHECK = "ws.savedColumns.pendingCheck";
   private static final String PENDING_SEPARATOR = "\u0001";
   // the loading mask of the check endpoint waits longer than this, see VariableInputDialogController
   static final long MAX_CHECK_TIME_LIMIT = 240000L;
   private static final String CHECK_TIME_LIMIT_PROPERTY = "worksheet.savedColumns.check.limit";
   private static final Logger LOG = LoggerFactory.getLogger(VariableInputDialogService.class);
}
