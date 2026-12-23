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
import { Component, ElementRef, EventEmitter, Input, OnInit, Output } from "@angular/core";
import { NgbModal, NgbTooltip } from "@ng-bootstrap/ng-bootstrap";
import { WorksheetBrowserInfo } from "../../../../data/model/worksheet-browser-info";
import { Observable } from "rxjs";
import { ScheduleTaskModel } from "../../../../../../../../shared/schedule/model/schedule-task-model";
import { TaskFolderBrowserModel } from "../../../model/task-folder-browser-model";
import { DataSourceInfo } from "../../../../data/model/data-source-info";
import { TreeNodeModel } from "../../../../../widget/tree/tree-node-model";
import { ListboxNavDirective } from "../../../../../widget/listbox-nav/listbox-nav.directive";
import { GuiTool } from "../../../../../common/util/gui-tool";


@Component({
    selector: "task-folder-browser",
    templateUrl: "task-folder-browser.component.html",
    styleUrls: ["task-folder-browser.component.scss"],
    imports: [NgbTooltip, ListboxNavDirective]
})
export class TaskFolderBrowserComponent implements OnInit{
   @Input() browserView: TaskFolderBrowserModel;
   @Input() selectedFolders: TreeNodeModel[] = [];
   @Input() folderSelectable: boolean = false;
   @Input() showBreadcrumb: boolean = true;
   @Input() multiSelect: boolean = false;
   @Input() folderIcon: string = "folder-icon";
   @Input() openFolderPath: string;
   @Input() openFolderScope: number;
   @Input() openFolderRequest: (path: string) => Observable<TaskFolderBrowserModel>;
   @Input() openFolderError: string = "_#(js:admin.status.error)";
   @Input() initView: boolean = true;
   @Input() breadcrumbTooltip: string = null;
   @Input() rootLabel: string;


   @Output() selectionChange = new EventEmitter<TreeNodeModel>();

   constructor(private modalService: NgbModal, private elementRef: ElementRef<HTMLElement>) {
   }

   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   ngOnInit(): void {
      if (this.initView) {
         // open root folder if should get view on init
         this.openFolder(this.openFolderPath || "/");
      }
   }

   openFolder(path: string, focusList: boolean = false): void {
      this.openFolderRequest(path).subscribe(
          data => {
             this.browserView = data;
             this.selectedFolders = [];

             this.selectionChange.emit(null);

             if(focusList) {
                // the row that held the focus was replaced: put the focus on the new list
                setTimeout(() => this.focusFirstRow());
             }
          }
      );
   }

   /**
    * Tab stop of a folder row (modern look): the selected row, else the first. The listbox
    * directive moves it with the arrow keys.
    */
   rowTabIndex(folder: TreeNodeModel, first: boolean): number {
      return this.selectedFolders.length > 0 ? (this.isItemSelected(folder) ? 0 : -1)
         : (first ? 0 : -1);
   }

   /** Right arrow on a focused folder row opens it, when it has children. */
   openFolderByKey(folder: TreeNodeModel, event: Event): void {
      if(!folder.leaf) {
         event.preventDefault();
         this.openFolder(folder.data.path, true);
      }
   }

   /** Left arrow or Backspace on a focused folder row goes up one level. */
   openParentByKey(event: Event): void {
      if(!!this.browserView && !this.browserView.root) {
         event.preventDefault();
         this.openParentFolder(true);
      }
   }

   private focusFirstRow(): void {
      const rows = this.elementRef.nativeElement
         .querySelectorAll<HTMLElement>(".files-browser__list [role=option]");
      const row = Array.from(rows).find(r => r.tabIndex === 0) ?? rows[0];
      row?.focus();
   }

   getFolderName(folder: TreeNodeModel) {
      if(!folder || !folder.label || folder.data.path === "/") {
         return this.rootLabel;
      }

      return folder.label;
   }

   currentFolderName(): string {
      let name: string = "..";

      if(!!this.browserView.paths && this.browserView.paths.length > 0) {
         let parentNode = this.browserView.paths[this.browserView.paths.length - 1];

         if(!!parentNode && parentNode.label) {
            name = parentNode.label;
         }
         else if(!!parentNode && parentNode.data.path == "/") {
            name = this.rootLabel;
         }
      }

      return name;
   }

   /** Name of the folder the up row leads to. */
   parentFolderName(): string {
      const paths = this.browserView?.paths;
      return paths && paths.length > 1 ? this.getFolderName(paths[paths.length - 2]) : "";
   }

   /**
    * Emit the currently selected items.
    */
   notifySelectionChange(): void {
      this.selectionChange.emit(this.selectedFolders[0]);
   }

   openParentFolder(focusList: boolean = false): void {
      const parent: TreeNodeModel = this.browserView.paths[this.browserView.paths.length - 2];
      this.openFolder(parent.data.path, focusList);
   }

   /**
    * Check if the item path is found in the related seleted items array.
    * @returns {boolean}   true if the item is currently selected
    */
   isItemSelected(item: TreeNodeModel): boolean {
      return !!this.selectedFolders
          .find(folder => folder.data.path === item.data.path);
   }

   /**
    * Select a folder path and notify parent of selection.
    * @param folder  the tree node selected
    */
   selectFolder(folder: TreeNodeModel): void {
      this.selectedFolders = [folder];
      this.notifySelectionChange();
   }
}
