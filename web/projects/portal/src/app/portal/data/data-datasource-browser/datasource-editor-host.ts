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
import { ActivatedRoute, NavigationExtras, ParamMap, Router } from "@angular/router";
import { Observable } from "rxjs";

/**
 * Where a data source editor (data source, database, XMLA, listing chooser, physical view,
 * logical model, VPM and the two model browsers) gets its inputs and how it leaves.
 *
 * The editors never read the browser URL or call the Router themselves. In the Portal the
 * {@link RouteDatasourceEditorHost} forwards to the ActivatedRoute and Router, so the Portal
 * data tab behaves as before. Composer provides its own host that keeps the inputs in a
 * workspace tab and turns the same navigation commands into tab actions.
 */
export abstract class DatasourceEditorHost {
   /** The route-style parameters (path and matrix parameters) of the editor page. */
   abstract get paramMap(): Observable<ParamMap>;

   /** The query parameters of the editor page. */
   abstract get queryParamMap(): Observable<ParamMap>;

   /**
    * Go to another page. The commands are the ones used with the Portal router, for example
    * <code>["/portal/tab/data/datasources"]</code> to leave to the listing.
    */
   abstract navigate(commands: any[], extras?: NavigationExtras): Promise<boolean>;

   /** True when the editor runs in a workspace tab and not on a routed page. */
   get inTab(): boolean {
      return false;
   }

   /** Tell the host that a data source or model was saved, created, renamed, moved or deleted. */
   saved(): void {
   }
}

/** The host of the Portal data tab, backed by the router. */
export class RouteDatasourceEditorHost extends DatasourceEditorHost {
   constructor(private route: ActivatedRoute, private router: Router) {
      super();
   }

   get paramMap(): Observable<ParamMap> {
      return this.route.paramMap;
   }

   get queryParamMap(): Observable<ParamMap> {
      return this.route.queryParamMap;
   }

   navigate(commands: any[], extras?: NavigationExtras): Promise<boolean> {
      return extras ? this.router.navigate(commands, extras) : this.router.navigate(commands);
   }
}

/**
 * Pick the host of an editor: the one provided by the hosting page, or else the route host.
 */
export function resolveEditorHost(host: DatasourceEditorHost | null, route: ActivatedRoute | null,
                                  router: Router | null): DatasourceEditorHost
{
   return host || new RouteDatasourceEditorHost(route, router);
}
