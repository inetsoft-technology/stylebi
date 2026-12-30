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
import { Component, EventEmitter, Input, Output } from "@angular/core";

/** A dashboard as the Info tab shows it; only the name and path are certain. */
export interface DashboardInfo {
   name: string;
   path: string;
   description?: string;
   createdBy?: string;
   createdDateLabel?: string;
   modifiedDateLabel?: string;
   /** The asset type of the data the dashboard is built on. */
   baseType?: string;
   basePath?: string;
}

const BASE_TYPES: { [type: string]: string } = {
   WORKSHEET: "_#(js:Data Worksheet)",
   LOGIC_MODEL: "_#(js:Logical Model)",
   PHYSICAL_TABLE: "_#(js:Table)",
   TABLE: "_#(js:Table)",
   QUERY: "_#(js:Query)"
};

/** The dashboard view of the Info tab, in the layout of the worksheet view. Read only. */
@Component({
   selector: "dashboard-info",
   templateUrl: "./dashboard-info.component.html",
   styleUrls: ["../../../portal/data/data-datasource-browser/asset-description/asset-description.component.scss"],
   standalone: true
})
export class DashboardInfoComponent {
   @Input() dashboard: DashboardInfo;
   @Output() onClose: EventEmitter<void> = new EventEmitter();

   get baseTypeLabel(): string {
      return BASE_TYPES[this.dashboard?.baseType] ?? "";
   }
}
