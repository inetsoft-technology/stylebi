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
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { GuiTool } from "../../common/util/gui-tool";
import { Tool } from "../../../../../shared/util/tool";
import { ComponentTool } from "../../common/util/component-tool";
import { FileFormatPaneModel } from "../model/file-format-pane-model";
import { FileFormatType } from "../model/file-format-type";
import { UntypedFormGroup, FormsModule } from "@angular/forms";
import { EnterClickDirective } from "../../widget/directive/enter-click.directive";
import { LargeFormFieldComponent } from "../../widget/large-form-field/large-form-field.component";
import { CSVConfigPane } from "../../widget/schedule/csv-config-pane.component";
import { CustomSelectOption, CustomSelectComponent } from "../../widget/custom-select/custom-select.component";

@Component({
    selector: "file-format-pane",
    templateUrl: "file-format-pane.component.html",
    styleUrls: ["file-format-pane.component.scss"],
    imports: [FormsModule, CSVConfigPane, LargeFormFieldComponent, EnterClickDirective, CustomSelectComponent]
})
export class FileFormatPane implements OnInit {
   @Input() model: FileFormatPaneModel;
   @Input() exportTypes: {label: string, value: string}[] = [];
   @Input() email: boolean = false;
   @Input() parentForm: UntypedFormGroup;
   @Input() supportCSVTableSelect: boolean = false;
   FileFormatType = FileFormatType;
   types: any[];
   get formatTypeSelectOptions(): CustomSelectOption<number>[] {
      return this.types?.map((type) => {
         // Modern look: CSV stays in the list but is greyed out when the dashboard has no tables.
         if(type.value == FileFormatType.EXPORT_TYPE_CSV && this.csvUnavailable) {
            return {
               label: "_#(js:CSV (no tables in this dashboard))",
               value: type.value,
               disabled: true
            };
         }

         return {
            label: type.label,
            value: type.value
         };
      }) ?? [];
   }

   private static nextId = 0;
   // Unique prefix for the ids that aria-labelledby/aria-describedby point to (modern look).
   readonly uid: string = "file-format-pane-" + FileFormatPane.nextId++;
   // Roving tab stop of the bookmark listbox, and the row Shift+Click/Shift+Arrow extend from.
   // -1 = none. Modern look only.
   focusIndex: number = -1;
   anchorIndex: number = -1;

   constructor(private modalService: NgbModal) {
   }

   ngOnInit() {
      this.types = [];
      let found = false;
      const csvUnavailable = this.csvUnavailable;

      for(let i = 0; i < this.exportTypes.length; i++) {
         const etype = this.exportTypes[i].value;
         const label = this.exportTypes[i].label;
         this.types.push({ label: this.email && etype == "PNG" ? "_#(js:Embedded PNG)" : label,
            value: this.getExport(etype) });
         found = found || this.model.formatType == this.getExport(etype) &&
            !(csvUnavailable && this.getExport(etype) == FileFormatType.EXPORT_TYPE_CSV);
      }

      if(!found && this.types != null && this.types.length > 0) {
         // a CSV entry that is greyed out (modern look, no tables) is not a first choice
         const first = csvUnavailable ?
            this.types.find(t => t.value != FileFormatType.EXPORT_TYPE_CSV) : null;
         this.model.formatType = (first || this.types[0]).value;
      }
   }

   changeFormatType(type: number) {
      this.model.formatType = type;
      this.anchorIndex = -1;

      if(type == FileFormatType.EXPORT_TYPE_HTML) {
         this.model.includeCurrent = true;
         this.model.selectedBookmarks = [];
      }

      if(this.model && type == FileFormatType.EXPORT_TYPE_CSV &&
         Tool.isEmpty(this.model.tableDataAssemblies))
      {
         ComponentTool.showMessageDialog(this.modalService, "_#(js:Error)",
            "_#(js:common.repletAction.exportFailed.cvs)");
      }
   }

   updateOnlyDataComponents(matchLayout: boolean) {
      if(matchLayout) {
         this.model.onlyDataComponents = false;
      }
   }

   getExport(type: string) {
      if(type.toLowerCase() == "excel") {
         return FileFormatType.EXPORT_TYPE_EXCEL;
      }
      else if(type.toLowerCase() == "powerpoint") {
         return FileFormatType.EXPORT_TYPE_POWERPOINT;
      }
      else if(type.toLowerCase() == "pdf") {
         return FileFormatType.EXPORT_TYPE_PDF;
      }
      else if(type.toLowerCase() == "snapshot") {
         return FileFormatType.EXPORT_TYPE_SNAPSHOT;
      }
      else if(type.toLowerCase() == "png") {
         return FileFormatType.EXPORT_TYPE_PNG;
      }
      else if(type.toLowerCase() == "html") {
         return FileFormatType.EXPORT_TYPE_HTML;
      }
      else if(type.toLowerCase() == "csv") {
         return FileFormatType.EXPORT_TYPE_CSV;
      }

      return FileFormatType.EXPORT_TYPE_EXCEL;
   }

   selectBookmark(bookmark: string, index: number, event: MouseEvent): void {
      if(this.model.formatType == FileFormatType.EXPORT_TYPE_HTML) {
         return;
      }

      let selectedIndex: number = this.model.selectedBookmarks.indexOf(bookmark);

      if(event.shiftKey) {
         let firstIndex: number = 0;

         if(this.model.selectedBookmarks.length > 0) {
            let startIndex: number = this.model.allBookmarks.indexOf(this.model.selectedBookmarks[0]);

            if(startIndex < index) {
               firstIndex = startIndex;
            }
            else {
               firstIndex = index;
               index = startIndex;
            }
         }

         this.model.selectedBookmarks = [];

         for(let i: number = firstIndex; i <= index; i++) {
            this.model.selectedBookmarks.push(this.model.allBookmarks[i]);
         }
      }
      else if(event.ctrlKey || event.metaKey) {
         if(selectedIndex == -1) {
            this.model.selectedBookmarks.push(bookmark);
         }
         else {
            this.model.selectedBookmarks.splice(selectedIndex, 1);
         }
      }
      else {
         this.model.selectedBookmarks = [bookmark];
      }
   }

   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   // Classic keeps no tooltip (the reason lines of the modern look replace it); always null here.
   get expandSelectionsDisabledReason(): string | null {
      return null;
   }

   get onlyDataComponentsDisabledReason(): string | null {
      return null;
   }

   // Modern look: CSV cannot be exported when the dashboard has no tables.
   get csvUnavailable(): boolean {
      return this.vizShell && !!this.model && Tool.isEmpty(this.model.tableDataAssemblies);
   }

   get htmlFormat(): boolean {
      return this.model.formatType == FileFormatType.EXPORT_TYPE_HTML;
   }

   get expandSelectionsDisabled(): boolean {
      return !this.model.expandEnabled || !!this.model.matchLayout ||
         !!this.model.onlyDataComponents &&
         this.model.formatType == FileFormatType.EXPORT_TYPE_EXCEL;
   }

   get onlyDataComponentsDisabled(): boolean {
      return !this.model.expandEnabled || !!this.model.matchLayout;
   }

   // PDF only, and only when the dashboard has dark content. Does not depend on the Data Size
   // section, which is hidden for a PDF with a print layout.
   get lightExportVisible(): boolean {
      return this.model.formatType == FileFormatType.EXPORT_TYPE_PDF && !!this.model.darkContent;
   }

   get lightExportHintId(): string {
      return this.uid + "-light-export-hint";
   }

   get dataSizeReasonId(): string {
      return this.uid + "-data-size-reason";
   }

   // The single reason line of the Data Size section (modern look); at most one shows.
   get dataSizeReason(): string | null {
      if(!this.model.expandEnabled) {
         return "_#(js:Expand Components isn't available for your account.)";
      }

      if(this.model.matchLayout) {
         return "_#(js:Available with Expand Components.)";
      }

      if(this.model.onlyDataComponents &&
         this.model.formatType == FileFormatType.EXPORT_TYPE_EXCEL)
      {
         return "_#(js:Not used with Only Data Elements.)";
      }

      return null;
   }

   // True when the export would contain nothing: Current View off and no bookmark ticked. Not for
   // Snapshot (no such controls) or HTML (forces Current View on).
   static nothingToExport(model: FileFormatPaneModel): boolean {
      return !!model && model.formatType != FileFormatType.EXPORT_TYPE_SNAPSHOT &&
         model.formatType != FileFormatType.EXPORT_TYPE_HTML && !model.includeCurrent &&
         (model.selectedBookmarks?.length ?? 0) == 0;
   }

   isBookmarkSelected(bookmark: string): boolean {
      return this.model.selectedBookmarks.indexOf(bookmark) != -1;
   }

   // Index of the row that holds the single tab stop of the list.
   get rovingIndex(): number {
      const count = this.model.allBookmarks.length;

      if(this.focusIndex >= 0 && this.focusIndex < count) {
         return this.focusIndex;
      }

      const first = this.model.allBookmarks.findIndex(b => this.isBookmarkSelected(b));
      return first >= 0 ? first : 0;
   }

   rowTabindex(index: number): number | null {
      return this.htmlFormat ? null : index == this.rovingIndex ? 0 : -1;
   }

   onRowFocus(index: number): void {
      this.focusIndex = index;
   }

   // Modern look: a click toggles that row only (Ctrl/Cmd the same); Shift ticks the range from
   // the anchor row.
   onRowClick(index: number, event: MouseEvent): void {
      if(this.htmlFormat) {
         return;
      }

      this.focusIndex = index;

      if(event.shiftKey && this.anchorIndex >= 0) {
         this.tickRange(this.anchorIndex, index);
      }
      else {
         this.toggleRow(index);
         this.anchorIndex = index;
      }
   }

   onListKeydown(event: KeyboardEvent): void {
      const row = (event.target as HTMLElement)?.closest?.("[role=option]") as HTMLElement;

      if(this.htmlFormat || !row) {
         return;
      }

      const index = Number(row.getAttribute("data-index"));
      const last = this.model.allBookmarks.length - 1;
      let next: number;

      switch(event.key) {
      case "ArrowDown":
         next = Math.min(index + 1, last);
         break;
      case "ArrowUp":
         next = Math.max(index - 1, 0);
         break;
      case "Home":
         next = 0;
         break;
      case "End":
         next = last;
         break;
      case " ":
      case "Spacebar":
      case "Enter":
         event.preventDefault();
         event.stopPropagation();
         this.toggleRow(index);
         this.anchorIndex = index;
         return;
      case "a":
      case "A":
         if(event.ctrlKey || event.metaKey) {
            event.preventDefault();
            event.stopPropagation();
            this.model.selectedBookmarks = this.model.allBookmarks.concat([]);
         }

         return;
      default:
         return;
      }

      event.preventDefault();
      event.stopPropagation();

      if(event.shiftKey) {
         if(this.anchorIndex < 0) {
            this.anchorIndex = index;
         }

         this.tickRange(this.anchorIndex, next);
      }
      else {
         this.anchorIndex = next;
      }

      this.focusIndex = next;
      const target = (event.currentTarget as HTMLElement)
         ?.querySelectorAll<HTMLElement>("[role=option]")[next];
      target?.focus();
      target?.scrollIntoView?.({ block: "nearest" });
   }

   private toggleRow(index: number): void {
      const bookmark = this.model.allBookmarks[index];
      const at = this.model.selectedBookmarks.indexOf(bookmark);

      if(at == -1) {
         this.model.selectedBookmarks.push(bookmark);
      }
      else {
         this.model.selectedBookmarks.splice(at, 1);
      }
   }

   // Ticks every row from one index to the other, both included; other rows are unchanged.
   private tickRange(from: number, to: number): void {
      for(let i = Math.min(from, to); i <= Math.max(from, to); i++) {
         const bookmark = this.model.allBookmarks[i];

         if(bookmark != null && !this.isBookmarkSelected(bookmark)) {
            this.model.selectedBookmarks.push(bookmark);
         }
      }
   }

   selectAll(): void {
      this.anchorIndex = -1;
      this.model.selectedBookmarks = this.model.allBookmarks.concat([]);
   }

   clearAll(): void {
      this.anchorIndex = -1;
      this.model.selectedBookmarks = [];
   }

   get matchLayoutVisible(): boolean {
      return this.model.formatType != FileFormatType.EXPORT_TYPE_HTML &&
         this.model.formatType != FileFormatType.EXPORT_TYPE_CSV &&
         (this.model.formatType != FileFormatType.EXPORT_TYPE_PDF || !this.model.hasPrintLayout);
   }
}
