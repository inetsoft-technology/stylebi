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
import { NgTemplateOutlet } from "@angular/common";
import { Component } from "@angular/core";
import { AssetClientService } from "../../../common/asset-client/asset-client.service";
import { DashboardStrategy } from "./dashboard-strategy";
import { DatasourcesManagerComponent } from "./datasources-manager.component";
import { ROOT_PAGE_STRATEGY } from "./root-page-strategy";

/**
 * The page of the Dashboards root tab: the shared root page with the dashboard strategy. It has
 * the template and styles of the Data Sources page.
 */
@Component({
   selector: "dashboard-root-page",
   templateUrl: "datasources-manager.component.html",
   styleUrls: ["datasources-manager.component.scss"],
   providers: [AssetClientService, DashboardStrategy,
               { provide: ROOT_PAGE_STRATEGY, useExisting: DashboardStrategy }],
   imports: [NgTemplateOutlet]
})
export class DashboardRootPageComponent extends DatasourcesManagerComponent {
}
