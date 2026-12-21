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
import { Component, Input, OnInit } from "@angular/core";
import { UntypedFormGroup } from "@angular/forms";
import { TreeNodeModel } from "../../../widget/tree/tree-node-model";
import { GaugeGeneralPaneModel } from "../../data/vs/gauge-general-pane-model";
import { SizePositionPane } from "../../../vsobjects/dialog/size-position-pane.component";
import { PaddingPane } from "../../../vsobjects/dialog/padding-pane.component";
import { TipPane } from "../../../vsobjects/dialog/graph/tip-pane.component";
import { FacePane } from "./face-pane.component";
import { NumberRangePane } from "./number-range-pane.component";
import { OutputGeneralPane } from "./output-general-pane.component";
import { DashboardPaper } from "./dashboard-paper";

@Component({
    selector: "gauge-general-pane",
    templateUrl: "gauge-general-pane.component.html",
    imports: [
        OutputGeneralPane,
        NumberRangePane,
        FacePane,
        TipPane,
        PaddingPane,
        SizePositionPane,
    ]
})
export class GaugeGeneralPane implements OnInit {
   @Input() model: GaugeGeneralPaneModel;
   @Input() assemblyName: string;
   @Input() form: UntypedFormGroup;
   @Input() variableValues: string[];
   @Input() linkUri: string;
   @Input() dashboardPaper: DashboardPaper = "light";
   @Input() vsId: string = null;
   @Input() columnTreeRoot: TreeNodeModel = null;
   @Input() functionTreeRoot: TreeNodeModel = null;
   @Input() operatorTreeRoot: TreeNodeModel = null;
   @Input() scriptDefinitions: any = null;

   ngOnInit(): void {
      this.form.addControl("outputGeneralPaneForm", new UntypedFormGroup({}));
      this.form.addControl("numberRangePaneForm", new UntypedFormGroup({}));
      this.form.addControl("sizePositionPaneForm", new UntypedFormGroup({}));
   }
}
