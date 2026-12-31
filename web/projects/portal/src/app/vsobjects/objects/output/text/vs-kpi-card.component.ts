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
import { Component, Input } from "@angular/core";
import { KpiCardLookModel } from "../../../model/output/vs-text-model";
import { RichTitleModel } from "../../../model/rich-title-model";
import { VSRichTitle } from "../../title/vs-rich-title.component";

/** The inside of a KPI card: fill, stripes and pieces. Its user places it. */
@Component({
   selector: "vs-kpi-card",
   templateUrl: "vs-kpi-card.component.html",
   styleUrls: ["vs-kpi-card.component.scss"],
   imports: [VSRichTitle],
   host: {
      "[style.background-color]": "background",
      "[style.border-radius.px]": "look.innerCorner"
   }
})
export class VSKpiCard {
   @Input() look: KpiCardLookModel;
   @Input() background: string;
   @Input() richTitle: RichTitleModel | null = null;
   @Input() spoken: string;
   @Input() interactive: boolean = false;
}
