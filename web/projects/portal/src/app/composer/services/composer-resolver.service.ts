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
import { HttpClient, HttpParams } from "@angular/common/http";
import { inject } from "@angular/core";
import { ActivatedRouteSnapshot, ResolveFn, Router, RouterStateSnapshot } from "@angular/router";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { Observable, throwError } from "rxjs";
import { catchError, map } from "rxjs/operators";
import { ComponentTool } from "../../common/util/component-tool";
import { SetPrincipalCommand } from "../../vsobjects/command/set-principal-command";
import { readOwnedSheets } from "./owned-sheets";
import { WizAvailabilityService } from "../gui/wiz/services/wiz-availability.service";

const NO_PERMISSION_ERROR = "_#(js:composer.authorization.permissionDenied)";

export const composerResolver: ResolveFn<SetPrincipalCommand> = (route: ActivatedRouteSnapshot, state: RouterStateSnapshot): Observable<SetPrincipalCommand> => {
   const http = inject(HttpClient);
   const modalService = inject(NgbModal);
   const router = inject(Router);
   const wizAvailability = inject(WizAvailabilityService);

   // the sheets this tab had open before a reload are its own, not those of another window
   let params = new HttpParams();
   readOwnedSheets().forEach(id => params = params.append("ownRuntimeIds", id));

   return http.get<SetPrincipalCommand>("../api/viewsheet/get-principal", {params}).pipe(
      catchError((error) =>  {
         return throwError(error);
      })
   ).pipe(map((data: SetPrincipalCommand) => {
      // a server with the wiz service says so here, before the Composer starts (wiz migration D34)
      wizAvailability.applyServerProperties(data);

      if(!data.worksheetPermission && !data.viewsheetPermission && !data.tableStylePermission &&
         !data.scriptPermission) {
         ComponentTool.showMessageDialog(modalService, "_#(js:Error)", NO_PERMISSION_ERROR)
            .then(() => router.navigate(["/portal/tab/report"]));
      }

      return data;
   }));
}