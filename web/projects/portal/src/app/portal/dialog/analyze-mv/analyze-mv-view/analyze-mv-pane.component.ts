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
import { Component, EventEmitter, Input, OnInit, Output } from "@angular/core";
import { RepositoryEntryType } from "../../../../../../../shared/data/repository-entry-type.enum";
import { MaterializedModel } from "../../../../../../../shared/util/model/mv/materialized-model";
import { NameLabelTuple } from "../../../../../../../shared/util/name-label-tuple";
import { AnalyzeMVModel } from "../../../data/model/analyze-mv-model";
import { MVTreeModel } from "../../../data/model/mv-tree-model";
import { GuiTool } from "../../../../common/util/gui-tool";
import { SortColumnDirective } from "../../../../widget/directive/sort-column.directive";
import { FormsModule } from "@angular/forms";
import { CustomSelectOption, CustomSelectComponent } from "../../../../widget/custom-select/custom-select.component";

@Component({
    selector: "analyze-mv-pane",
    templateUrl: "./analyze-mv-pane.component.html",
    styleUrls: ["./analyze-mv-pane.component.scss"],
    imports: [FormsModule, SortColumnDirective, CustomSelectComponent]
})
export class AnalyzeMVPane implements OnInit {
   @Input() selectedNodes: MVTreeModel[] = [];
   @Input() analyzeMVModel: AnalyzeMVModel;
   @Input() securityEnabled = false;
   @Input() models: MaterializedModel[] = [];
   /** What the dialog is busy with, so the Delete button can say why it is unavailable. */
   @Input() loadingKind: "analyze" | "create" | "delete" | null = null;
   /** The Delete button was activated while it was available (modern look). */
   @Output() deleteRequested = new EventEmitter<void>();
   selectedMVs: MaterializedModel[] = [];
   sortType: any;
   tableHeaders: NameLabelTuple[] = [
      {name: "sheets", label: "_#(js:Asset)"},
      {name: "table", label: "_#(js:Table)"},
      {name: "users", label: "_#(js:Users)"},
      {name: "existString", label: "_#(js:Exists)"},
      {name: "dataString", label: "_#(js:Has Data)"},
      {name: "lastModifiedTime", label: "_#(js:Last Modified Time)"},
      {name: "cycle", label: "_#(js:Cycle)"}
   ];

   constructor() {
      this.selectedMVs = this.models.slice();
   }

   ngOnInit() {
   }

   selectionAll(select: boolean) {
      if(select) {
         this.selectedMVs = this.models.slice();
      }
      else {
         this.selectedMVs = [];
      }
   }

   selectionChanged(select: boolean, model: MaterializedModel) {
      if(select && !this.isModelSelected(model)) {
         this.selectedMVs.push(model);
      }
      else if(!select && this.isModelSelected(model)) {
         this.selectedMVs.splice(this.selectedMVs.indexOf(model), 1);
      }
   }

   isModelAllSelected(): boolean {
      return this.models && this.models.length > 0
         && !this.models.some(m => !this.selectedMVs.includes(m));
   }

   isModelSelected(model): boolean {
      return this.selectedMVs.includes(model);
   }

   // Modern look (Modern visualization on).
   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   // Modern look: why Delete is unavailable, or null when it is available.
   get deleteReason(): string | null {
      if(this.loadingKind === "analyze") {
         return "_#(js:Analyzing...)";
      }

      if(this.loadingKind === "delete") {
         return "_#(js:Deleting...)";
      }

      return !this.selectedMVs || this.selectedMVs.length === 0 ?
         "_#(js:Select at least one MV to delete.)" : null;
   }

   get deleteDisabled(): boolean {
      return !!this.deleteReason;
   }

   // Delete stays in the Tab order while unavailable (aria-disabled), so a click does nothing.
   deleteClicked(): void {
      if(!this.deleteDisabled) {
         this.deleteRequested.emit();
      }
   }

   // Enter and Space on a sortable header sort it, as a click does.
   activateHeader(event: Event): void {
      event.preventDefault();
      (event.currentTarget as HTMLElement).click();
   }

   changeSortType(sortType: any) {
      this.sortType = sortType;
   }

   isFullDataVisible(): boolean {
      return this.selectedNodes != null &&
         !!this.selectedNodes.find(node => node.type === RepositoryEntryType.VIEWSHEET);
   }

   get fullDataSelectOptions(): CustomSelectOption<boolean>[] {
      return [
         {
            value: true,
            label: "_#(em.mv.fullData)"
         },
         {
            value: false,
            label: "_#(em.mv.minData)"
         }
      ];
   }
}
