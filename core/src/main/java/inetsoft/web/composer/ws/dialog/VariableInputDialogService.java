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
import inetsoft.uql.ColumnSelection;
import inetsoft.uql.VariableTable;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.WSExecution;
import inetsoft.uql.schema.UserVariable;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.util.CoreTool;
import inetsoft.web.composer.ws.WorksheetControllerService;
import inetsoft.web.composer.ws.assembly.VariableAssemblyModelInfo;
import inetsoft.web.composer.ws.assembly.WorksheetEventUtil;
import inetsoft.web.composer.ws.command.WSCollectVariablesCommand;
import inetsoft.web.composer.ws.event.WSCollectVariablesOverEvent;
import inetsoft.web.viewsheet.service.CommandDispatcher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import java.security.Principal;
import java.util.ArrayList;
import java.util.List;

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

      for(Assembly assembly : assemblies) {
         AssetEventUtil.refreshTableLastModified(ws, assembly.getName(), true);

         // Opening a worksheet shows the saved columns of the tables (their metadata) as they
         // are and does not query the data sources: running the query of every table one after
         // another took minutes when a source was slow or failing, with a blank worksheet until
         // the last one was done. A table without saved columns still loads them here. The
         // saved columns of the other tables are checked against the source right after the
         // worksheet is shown, see refreshSavedColumns.
         if(assembly instanceof TabularTableAssembly &&
            !isColumnRefreshDeferred((TabularTableAssembly) assembly, event.initial()))
         {
            refreshTabularColumnSelection((TabularTableAssembly) assembly, box);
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

   static List<String> columnNames(TabularTableAssembly assembly) {
      List<String> names = new ArrayList<>();
      ColumnSelection columns = assembly.getColumnSelection();

      for(int i = 0; columns != null && i < columns.getAttributeCount(); i++) {
         names.add(columns.getAttribute(i).getName());
      }

      return names;
   }

   /**
    * Load the columns of the tables whose load was left out when the worksheet was opened, and
    * update a table whose columns changed. It runs after the worksheet is shown, so a slow or
    * failing source does not hold up opening it. A table that fails keeps its saved columns, and
    * the tables after the time limit are not checked.
    */
   @ClusterWriteMethod
   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public Void refreshSavedColumns(@ClusterProxyKey String runtimeId, Principal principal,
                                   CommandDispatcher commandDispatcher) throws Exception
   {
      RuntimeWorksheet rws = getRuntimeWorksheet(runtimeId, principal);
      AssetQuerySandbox box = rws.getAssetQuerySandbox();
      long deadline = System.currentTimeMillis() + REFRESH_TIME_LIMIT;
      boolean changed = false;

      for(Assembly assembly : rws.getWorksheet().getAssemblies()) {
         if(!(assembly instanceof TabularTableAssembly tabular) ||
            !isColumnRefreshDeferred(tabular, true))
         {
            continue;
         }

         if(System.currentTimeMillis() > deadline) {
            LOG.warn("Stopped checking the columns of the tables after {} ms, the saved " +
                     "columns of '{}' and the tables after it are used as they are",
                     REFRESH_TIME_LIMIT, tabular.getName());
            break;
         }

         List<String> before = columnNames(tabular);

         try {
            refreshTabularColumnSelection(tabular, box);
         }
         catch(Exception ex) {
            LOG.warn("Failed to load the columns of '{}', the saved columns are used",
                     tabular.getName(), ex);
            continue;
         }

         if(!before.equals(columnNames(tabular))) {
            changed = true;
            WorksheetEventUtil.refreshColumnSelection(rws, tabular.getName(), true,
                                                      commandDispatcher);
            WorksheetEventUtil.refreshAssembly(
               rws, tabular.getName(), false, commandDispatcher, principal);
         }
      }

      if(changed) {
         WorksheetEventUtil.layout(rws, commandDispatcher);
      }

      return null;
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

   private static final long REFRESH_TIME_LIMIT = 60000L;
   private static final Logger LOG = LoggerFactory.getLogger(VariableInputDialogService.class);
}
