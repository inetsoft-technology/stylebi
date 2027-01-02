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
import { Component, Input } from "@angular/core";
import { ChartBindingModel } from "../../data/chart/chart-binding-model";
import { GraphTypes } from "../../../common/graph-types";
import { ChartDataEditor } from "./chart-data-editor.component";
import { CityParentType, getMissingCityParent } from "../../util/geo-util";


@Component({
    selector: "chart-data-pane",
    templateUrl: "chart-data-pane.component.html",
    styleUrls: ["../data-pane.component.scss", "chart-data-pane.component.scss"],
    imports: [ChartDataEditor]
})

export class ChartDataPane {
   @Input() bindingModel: ChartBindingModel;
   @Input() grayedOutValues: string[] = [];

   isMapChart(): boolean {
      return this.bindingModel && GraphTypes.isGeo(this.bindingModel.chartType);
   }

   get missingCityParent(): CityParentType {
      return getMissingCityParent(this.bindingModel);
   }

   isTreemap(): boolean {
      return this.bindingModel && GraphTypes.isTreemap(this.bindingModel.chartType);
   }
}
