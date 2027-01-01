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

import inetsoft.cluster.*;
import inetsoft.report.composition.*;
import inetsoft.report.composition.execution.AssetQuery;
import inetsoft.report.composition.execution.AssetQuerySandbox;
import inetsoft.report.composition.execution.QueryPlanDetails;
import inetsoft.uql.asset.TableAssembly;
import inetsoft.uql.asset.Worksheet;
import inetsoft.util.Tool;
import inetsoft.web.portal.controller.database.QueryManagerService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import java.security.Principal;

@Service
@ClusterProxy
public class ShowPlanService {

   public ShowPlanService(WorksheetService worksheetService,
                          QueryManagerService queryManagerService)
   {
      this.worksheetService = worksheetService;
      this.queryManagerService = queryManagerService;
   }

   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public QueryTreeModel.QueryNode showPlan(@ClusterProxyKey String runtimeId, String tname,
                                                             Principal principal) throws Exception
   {
      RuntimeWorksheet rws = worksheetService.getWorksheet(runtimeId, principal);
      tname = Tool.byteDecode(tname);
      // a cube table name is resolved from its data source without a permission check
      // (Bug #77462)
      queryManagerService.checkCubeTableReadPermission(tname, principal);
      Worksheet ws = rws.getWorksheet();
      TableAssembly table = (TableAssembly) ws.getAssembly(tname);

      if(table != null) {
         AssetQuerySandbox box = rws.getAssetQuerySandbox();
         int mode = AssetQuerySandbox.RUNTIME_MODE; // always use runtime mode
         table = (TableAssembly) table.clone();
         AssetQuery query = AssetQuery.createAssetQuery(
            table, mode, box, false, -1L, true, true);
         query.setLevel(0);

         QueryTreeModel.QueryNode plan = query.getQueryPlan();
         Runnable restore = QueryPlanDetails.saveState(plan);

         try {
            QueryPlanDetails.annotate(query, plan);
         }
         catch(Exception ex) {
            // the classic dialog does not use the details, it must not fail because of them
            LOG.warn("Failed to add the details of the query plan of {}", tname, ex);
            restore.run();
         }

         return plan;
      }

      return null;
   }

   private static final Logger LOG = LoggerFactory.getLogger(ShowPlanService.class);
   private WorksheetService worksheetService;
   private final QueryManagerService queryManagerService;
}
