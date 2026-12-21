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
import { Component, EventEmitter, Input, Output } from "@angular/core";
import { TitlePropPaneModel } from "../model/title-prop-pane-model";
import { TreeNodeModel } from "../../widget/tree/tree-node-model";
import { FormsModule } from "@angular/forms";

import { DynamicComboBox } from "../../widget/dynamic-combo-box/dynamic-combo-box.component";

@Component({
    selector: "title-prop-pane",
    templateUrl: "title-prop-pane.component.html",
    styleUrls: ["title-prop-pane.component.scss"],
    imports: [
    DynamicComboBox,
    FormsModule
]
})
export class TitlePropPane {
   @Input() columnTreeRoot: TreeNodeModel = null;
   @Input() functionTreeRoot: TreeNodeModel = null;
   @Input() operatorTreeRoot: TreeNodeModel = null;
   @Input() scriptDefinitions: any = null;
   @Input() model: TitlePropPaneModel;
   @Input() variableValues: string[];
   @Input() vsId: string;
   @Input() assemblyName: string;
   @Input() inSelectionContainer: boolean = false;
   @Output() editRichTitle = new EventEmitter<void>();
}
