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
import { TabListPaneModel } from "../../data/vs/tab-list-pane-model";
import { FormsModule } from "@angular/forms";

import { ScrollableTableDirective } from "../../../widget/scrollable-table/scrollable-table.directive";
import { LargeFormFieldComponent } from "../../../widget/large-form-field/large-form-field.component";
import { SelectableRowsDirective } from "../../../widget/selectable-rows/selectable-rows.directive";

@Component({
    selector: "tab-list-pane",
    templateUrl: "tab-list-pane.component.html",
    styleUrls: ["tab-list-pane.component.scss"],
    imports: [SelectableRowsDirective, LargeFormFieldComponent, ScrollableTableDirective, FormsModule]
})
export class TabListPane implements OnInit {
   @Input() model: TabListPaneModel;
   selectedIndex: number = -1;

   ngOnInit(): void {
      for(let i = 0; i < this.model.assemblies.length; i++) {
         if(!this.model.labels[i]) {
            this.model.labels[i] = this.model.assemblies[i];
         }
      }
   }

   get variableSelected(): boolean {
      return this.selectedIndex != -1;
   }

   swap(swapIndex: number): void {
     this.model.assemblies.splice(swapIndex, 0,
         this.model.assemblies.splice(this.selectedIndex, 1)[0]);
      this.model.labels.splice(swapIndex, 0,
         this.model.labels.splice(this.selectedIndex, 1)[0]);
      this.selectedIndex = swapIndex;
   }
}
