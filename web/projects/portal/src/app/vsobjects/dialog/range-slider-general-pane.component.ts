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
import { TreeNodeModel } from "../../widget/tree/tree-node-model";
import { RangeSliderGeneralPaneModel } from "../model/range-slider-general-pane-model";
import { SizePositionPane } from "./size-position-pane.component";
import { PaddingPane } from "./padding-pane.component";
import { TitlePropPane } from "./title-prop-pane.component";

import { GeneralPropPane } from "./general-prop-pane.component";

@Component({
    selector: "range-slider-general-pane",
    templateUrl: "range-slider-general-pane.component.html",
    imports: [
    GeneralPropPane,
    TitlePropPane,
    PaddingPane,
    SizePositionPane
]
})
export class RangeSliderGeneralPane implements OnInit {
   @Input() model: RangeSliderGeneralPaneModel;
   @Input() assemblyName: string;
   @Input() form: UntypedFormGroup;
   @Input() vsId: string;
   @Input() variableValues: string[];
   @Input() columnTreeRoot: TreeNodeModel = null;
   @Input() functionTreeRoot: TreeNodeModel = null;
   @Input() operatorTreeRoot: TreeNodeModel = null;
   @Input() scriptDefinitions: any = null;

   ngOnInit(): void {
      this.form.addControl("generalForm", new UntypedFormGroup({}));
      this.form.addControl("sizePositionPaneForm", new UntypedFormGroup({}));
   }
}
