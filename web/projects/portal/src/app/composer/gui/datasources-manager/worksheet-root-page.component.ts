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
import { DatasourcesManagerComponent } from "./datasources-manager.component";
import { ROOT_PAGE_STRATEGY } from "./root-page-strategy";
import { WorksheetStrategy } from "./worksheet-strategy";

/**
 * The page of the Data Worksheets root tab: the shared root page with the worksheet strategy.
 * It has the template and styles of the Data Sources page.
 */
@Component({
   selector: "worksheet-root-page",
   templateUrl: "datasources-manager.component.html",
   styleUrls: ["datasources-manager.component.scss"],
   providers: [AssetClientService, WorksheetStrategy,
               { provide: ROOT_PAGE_STRATEGY, useExisting: WorksheetStrategy }],
   imports: [NgTemplateOutlet]
})
export class WorksheetRootPageComponent extends DatasourcesManagerComponent {
}
