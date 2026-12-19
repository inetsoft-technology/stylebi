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
import { Injector, runInInjectionContext } from "@angular/core";
import {
   ActivatedRouteSnapshot, CanActivateFn, convertToParamMap, RouterStateSnapshot
} from "@angular/router";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { Observable, of } from "rxjs";
import { map } from "rxjs/operators";
import { ComponentTool } from "../../common/util/component-tool";
import { canDatabaseCreateActivate } from "../../portal/services/can-database-create-activate.service";
import { canDatabaseModelActivate } from "../../portal/services/can-database-model-activate.service";
import { DatasourceEditorRequest } from "../data/datasource-editor-request";

const DATA_ROUTE = "/portal/tab/data/datasources";

/**
 * The route guard that the Portal puts on the page of the request, with the URL the guard reads.
 */
function guardOf(request: DatasourceEditorRequest): { guard: CanActivateFn, url: string } | null {
   const p = request.params;

   switch(request.kind) {
   case "listing":
      return { guard: canDatabaseCreateActivate, url: DATA_ROUTE + "/listing/" + p.parentPath };
   case "physicalView":
      return {
         guard: canDatabaseModelActivate,
         url: DATA_ROUTE + "/database/" + p.databasePath + "/physicalModel/" + p.physicalName
      };
   case "logicalModel":
      return {
         guard: canDatabaseModelActivate,
         url: DATA_ROUTE + "/database/" + p.databasePath + "/physicalModel/" + p.physicalModelName +
            "/logicalModel/" + p.logicalModelName
      };
   case "vpm":
      return { guard: canDatabaseModelActivate, url: DATA_ROUTE + "/database/vpm/" + p.vpmPath };
   default:
      return null;
   }
}

/**
 * Run the permission check the Portal runs when its route for this editor is entered (create
 * rights of the folder, model edit rights) and show a refusal the way the Portal does. Emits true
 * when the editor may open, so a user without the right never gets a blank tab.
 */
export function checkDatasourceEditorAccess(request: DatasourceEditorRequest,
                                            injector: Injector): Observable<boolean>
{
   const entry = guardOf(request);

   if(!entry) {
      return of(true);
   }

   const route = <ActivatedRouteSnapshot> {
      params: request.params,
      paramMap: convertToParamMap(request.params)
   };
   const state = <RouterStateSnapshot> { url: entry.url };
   const result = runInInjectionContext(injector, () => <Observable<boolean>> entry.guard(route, state));

   return result.pipe(map(allowed => {
      if(!allowed && (request.kind === "listing" || request.kind === "logicalModel")) {
         // these guards refuse silently in the Portal, a tab must not just stay empty
         ComponentTool.showMessageDialog(injector.get(NgbModal), "_#(js:Unauthorized)",
                                         "_#(js:data.databases.noEditPermissionError)");
      }

      return allowed;
   }));
}
