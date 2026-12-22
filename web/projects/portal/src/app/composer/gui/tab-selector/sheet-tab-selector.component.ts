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
import { ROOT_PAGES, rootPageKindOf } from "../../data/root-page-asset";
import { Component, Input, Output, EventEmitter } from "@angular/core";

import { Sheet } from "../../data/sheet";
import { Viewsheet } from "../../data/vs/viewsheet";
import { GuiTool } from "../../../common/util/gui-tool";
import { HttpParams } from "@angular/common/http";
import { Tool } from "../../../../../../shared/util/tool";
import { map, mergeMap } from "rxjs/operators";
import { from, of } from "rxjs";
import { ComponentTool } from "../../../common/util/component-tool";
import { StompClientService, ViewsheetClientService } from "../../../common/viewsheet-client";
import { DataTipService } from "../../../vsobjects/objects/data-tip/data-tip.service";
import { ModelService } from "../../../widget/services/model.service";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { ComposerTabModel } from "../composer-tab-model";
import { LibraryAsset } from "../../data/library-asset";
import { FixedDropdownService } from "../../../widget/fixed-dropdown/fixed-dropdown.service";
import { DropdownOptions } from "../../../widget/fixed-dropdown/dropdown-options";
import { ActionsContextmenuComponent } from "../../../widget/fixed-dropdown/actions-contextmenu.component";
import { AssemblyActionGroup } from "../../../common/action/assembly-action-group";
import { describeDatasourceEditor } from "../../data/datasource-editor-request";


/**
 * The worksheet tab selector component for the composer.
 */
@Component({
    selector: "sheet-tab-selector",
    templateUrl: "sheet-tab-selector.component.html",
    styleUrls: ["sheet-tab-selector.component.scss", "tab-selector-shared.scss"],
    imports: []
})
export class SheetTabSelectorComponent {
   /** Array of currently open tabs */
   @Input() tabs: ComposerTabModel[] = [];
   @Output() onTabSelected: EventEmitter<ComposerTabModel> = new EventEmitter<ComposerTabModel>();
   @Output() onTabClosed: EventEmitter<ComposerTabModel> = new EventEmitter<ComposerTabModel>();

   /** Emitted when the user asks to move the sheet of a tab into a new composer window. */
   @Output() onTabMoved: EventEmitter<ComposerTabModel> = new EventEmitter<ComposerTabModel>();

   /** The tab that holds the one tab stop of the strip (modern look); null follows the selection. */
   rovingIndex: number = null;

   constructor(private modelService: ModelService, private modalService: NgbModal,
               private dropdownService: FixedDropdownService)
   {
   }

   /** The modern look adds the tab keyboard and the tab roles. */
   get modern(): boolean {
      return GuiTool.isVizShell();
   }

   isTabStop(index: number): boolean {
      const selected = this.tabs.findIndex(tab => this.isSelected(tab));
      const stop = this.rovingIndex != null && this.rovingIndex < this.tabs.length ?
         this.rovingIndex : (selected >= 0 ? selected : 0);
      return index === stop;
   }

   /** Left/Right/Home/End move between tabs, Enter/Space select, Delete closes. */
   onTabKeydown(event: KeyboardEvent, tab: ComposerTabModel, index: number): void {
      if(!this.modern) {
         return;
      }

      let target = -1;

      switch(event.key) {
      case "ArrowRight":
         target = (index + 1) % this.tabs.length;
         break;
      case "ArrowLeft":
         target = (index - 1 + this.tabs.length) % this.tabs.length;
         break;
      case "Home":
         target = 0;
         break;
      case "End":
         target = this.tabs.length - 1;
         break;
      case "Enter":
      case " ":
         event.preventDefault();
         this.onSelect(tab);
         return;
      case "Delete":
         event.preventDefault();
         this.closeTab(tab);
         return;
      default:
         return;
      }

      event.preventDefault();
      this.rovingIndex = target;
      const links = (<HTMLElement> event.currentTarget).closest("ul")
         ?.querySelectorAll<HTMLElement>("a.nav-link");
      links?.[target]?.focus();
   }

   /** The icon class of a root page tab: the CSS class of its root row, never the label. */
   rootPageIcon(tab: ComposerTabModel): string {
      return tab?.type === "rootPage" ? ROOT_PAGES[rootPageKindOf(tab.asset.id)]?.iconClass : null;
   }

   /** The type icon of a data source editor tab. */
   editorIcon(tab: ComposerTabModel): string {
      if(tab.type !== "datasourceEditor") {
         return null;
      }

      switch((<any> tab.asset).kind) {
      case "database":
         return "database-icon";
      case "xmla":
         return "cube-icon";
      case "datasource":
         return "tabular-data-icon";
      case "physicalView":
         return "partition-icon";
      case "logicalModel":
         return "logical-model-icon";
      case "vpm":
      case "vpmBrowser":
         return "vpm-icon";
      case "modelBrowser":
         return "db-model-icon";
      case "assetInfo":
         return "info-icon";
      default:
         return "database-icon";
      }
   }

   /** The tooltip of a tab: a model tab names its database and kind. */
   getTooltip(tab: ComposerTabModel): string {
      const asset = <any> tab.asset;

      if(tab.type !== "datasourceEditor" || !asset.database) {
         return this.getLabel(tab);
      }

      const names = {
         physicalView: "_#(js:Physical View)", logicalModel: "_#(js:Logical Model)",
         vpm: "_#(js:VPM)"
      };
      const kind = names[asset.kind];
      const name = describeDatasourceEditor(asset.request).label;

      return kind ? asset.database + " / " + name + ", " + kind : this.getLabel(tab);
   }

   /** Only a saved viewsheet or worksheet can be moved to another window. */
   canMove(tab: ComposerTabModel): boolean {
      const sheet = <Sheet> tab?.asset;
      return (tab?.type === "viewsheet" || tab?.type === "worksheet") && !!sheet &&
         !sheet.newSheet && !!sheet.id && !(sheet instanceof Viewsheet && sheet.preview);
   }

   openContextMenu(event: MouseEvent, tab: ComposerTabModel): void {
      if(!this.canMove(tab)) {
         return;
      }

      event.preventDefault();
      const options: DropdownOptions = {
         position: {x: event.clientX, y: event.clientY},
         contextmenu: true,
      };
      const contextmenu: ActionsContextmenuComponent =
         this.dropdownService.open(ActionsContextmenuComponent, options).componentInstance;
      contextmenu.sourceEvent = event;
      contextmenu.actions = [new AssemblyActionGroup([{
         id: () => "composer-tab move-to-new-window",
         label: () => "_#(js:Move to New Window)",
         icon: () => "",
         enabled: () => true,
         visible: () => true,
         action: () => this.onTabMoved.emit(tab)
      }])];
   }

   isSelected(tab: ComposerTabModel): boolean {
      return tab?.asset.isFocused;
   }

   /**
    * Informs the component when a tab is selected.
    *
    * @param sheet the sheet that was selected
    */
   onSelect(tab: ComposerTabModel): void {
      if(!this.isSelected(tab)) {
         this.onTabSelected.emit(tab);
      }
   }

   /**
    * Closes the sheet.
    *
    * @param sheet the sheet to close
    */
   closeTab(tab: ComposerTabModel) {
      if(tab.type != "viewsheet") {
         this.onTabClosed.emit(tab);
         return;
      }

      let sheet: Sheet = <Sheet> tab.asset;

      const params = new HttpParams().set("runtimeId", Tool.byteEncode(sheet.runtimeId));
      this.modelService.getModel("../api/vs/checkFormTables", params)
         .pipe(
            mergeMap((showConfirm) => {
               if(showConfirm) {
                  const msg: string = "_#(js:common.warnUnsavedChanges)";
                  return from(
                     ComponentTool.showConfirmDialog(this.modalService, "_#(js:Confirm)", msg)
                  ).pipe(map((result) => result === "ok"));
               }
               else {
                  return of(true);
               }
            })
         )
         .subscribe((close: boolean) => {
            if(close) {
               this.onTabClosed.emit(tab);
            }
         });
   }

   /** Returns css suffix according to type of sheet. */
   getTabClass(tab: ComposerTabModel): string {
      let clazz: string = "";

      switch(tab.type) {
         case "viewsheet":
            clazz = "viewsheet";
            break;
         case "worksheet":
            clazz = "worksheet";
            break;
         case "script":
            clazz = "script";
            break;
         case "tableStyle":
            clazz = "tableStyle";
            break;
         case "datasourceEditor":
            clazz = "datasourceEditor";
            break;
         case "datasources":
            clazz = "datasources";
            break;
         case "rootPage":
            clazz = "rootPage";
            break;
         default:
      }

      return clazz;
   }

   getLabel(tab: ComposerTabModel): string {
      if(tab.type === "datasources") {
         return "_#(js:Data Sources)";
      }

      if(tab.type === "rootPage") {
         return ROOT_PAGES[rootPageKindOf(tab.asset.id)]?.label ?? tab.asset.label;
      }

      if(tab.asset.label != null && tab.asset.label.startsWith("Untitled")) {
         let left = tab.asset.label.substring(8);

         if(!isNaN(parseInt(left, 10))) {
            return "_#(js:Untitled)" + left;
         }
      }

      return tab.asset.label != null ? tab.asset.label : "";
   }

   get isEdge(): boolean {
      return GuiTool.isEdge();
   }

   isModified(tab: ComposerTabModel): boolean {
      if(tab.type == "viewsheet" || tab.type == "worksheet") {
         return (<Sheet> tab.asset).isModified();
      }
      else {
         return (<LibraryAsset> tab.asset).isModified;
      }
   }
}
